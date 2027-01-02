package io.a1ex.llm;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import com.fasterxml.jackson.databind.JsonNode;
import io.a1ex.common.util.JsonCodec;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import io.a1ex.common.model.*;
import io.a1ex.storage.ProviderCredentials;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

class ProviderConnectionTesterTest extends Fixture {
    HttpServer http;
    ModelProfileRegistry registry = new ModelProfileRegistry();
    ProviderConnectionTester tester;

    @BeforeEach void start() throws Exception {
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.start();
        tester = new ProviderConnectionTester(credentials, registry);
    }

    @AfterEach void stop() { http.stop(0); }

    ProviderConfig config(ProviderType type) {
        return new ProviderConfig("test", "Test", type, type == ProviderType.OLLAMA ? AuthMode.LOCAL_NONE : AuthMode.API_KEY,
                "http://127.0.0.1:" + http.getAddress().getPort() + "/v1", "model", Map.of(), null, true, false);
    }

    @Test void ollamaTagsAreDiscoveredAtRoot() {
        http.createContext("/api/tags", ex -> {
            byte[] bytes = "{\"models\":[{\"name\":\"custom:7b\"}]}".getBytes();
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        var p = config(ProviderType.OLLAMA);
        assertThat(tester.test(p).discoveredModels()).containsExactly("custom:7b");
        assertThat(registry.catalog(List.of(p))).extracting(ModelProfile::modelId).contains("custom:7b");
    }

    @Test void compatibleEndpointUsesVaultWithoutEchoingFailures() {
        var p = config(ProviderType.OPENAI);
        assertThat(tester.test(p).ok()).isFalse();
        credentials.save(p, new ProviderCredentials.Secrets("sk-private", Map.of("X-A", "yes")));
        http.createContext("/v1/models", ex -> {
            var headers = ex.getRequestHeaders();
            boolean valid = "Bearer sk-private".equals(headers.getFirst("Authorization")) && "yes".equals(headers.getFirst("X-A"));
            var bytes = "{\"data\":[{\"id\":\"mock\"}]}".getBytes();
            ex.sendResponseHeaders(valid ? 200 : 403, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        assertThat(tester.test(p).discoveredModels()).containsExactly("mock");
        http.removeContext("/v1/models");
        assertThat(tester.test(p).error()).doesNotContain("private").contains("404");
    }

    @Test void realLangChainAdapterParsesStreamingToolAndUsage() {
        var p = config(ProviderType.OPENAI);
        credentials.save(p, new ProviderCredentials.Secrets("sk-private", Map.of("X-A", "test")));
        var request = new AtomicReference<String>();
        http.createContext("/v1/chat/completions", ex -> {
            request.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String data = """
                    data: {"choices":[{"index":0,"delta":{"role":"assistant","reasoning_content":"why"}}]}

                    data: {"choices":[{"index":0,"delta":{"content":"<think>abc</think>ok"}}]}

                    data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"c","type":"function","function":{"name":"clock","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}

                    data: {"choices":[],"usage":{"prompt_tokens":9,"completion_tokens":4,"total_tokens":13}}

                    data: [DONE]

                    """;
            byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        var client = new LangChain4jLlmClient(credentials);
        var text = new StringBuilder();
        var thought = new StringBuilder();
        var schema = dev.langchain4j.model.chat.request.json.JsonObjectSchema.builder().addProperty("zone",
                dev.langchain4j.model.chat.request.json.JsonRawSchema.from("{\"type\":\"string\"}")).build();
        var tool = dev.langchain4j.agent.tool.ToolSpecification.builder().name("clock").description("time")
                .parameters(schema).build();
        var result = client.stream(new LlmClient.Request(p, registry.resolve(p, null),
                List.of(UserMessage.from("test")), List.of(tool)), text::append, thought::append);
        assertThat(request.get()).contains("clock", "zone");
        assertThat(result.message().toolExecutionRequests().getFirst().name()).isEqualTo("clock");
        assertThat(text.toString()).isEqualTo("ok");
        assertThat(thought.toString()).isEqualTo("whyabc");
        assertThat(result.promptTokens()).isEqualTo(9);
        assertThat(result.completionTokens()).isEqualTo(4);
    }

    @Test void deepSeekReplaysOnlyActualReasoningAndMatchingToolIds() {
        var p = config(ProviderType.DEEPSEEK);
        credentials.save(p, new ProviderCredentials.Secrets("sk-fake", Map.of()));
        var bodies = new java.util.concurrent.CopyOnWriteArrayList<JsonNode>();
        http.createContext("/v1/chat/completions", ex -> {
            bodies.add(JsonCodec.read(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), JsonNode.class));
            String data = """
                    data: {"choices":[{"index":0,"delta":{"role":"assistant","reasoning_content":"sample"}}]}

                    data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call1","type":"function","function":{"name":"current_time","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}

                    data: [DONE]

                    """;
            byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "text/event-stream");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        var client = new LangChain4jLlmClient(credentials);
        var profile = registry.resolve(p, "deepseek-flash");
        var tool = dev.langchain4j.agent.tool.ToolSpecification.builder().name("current_time").description("time").build();
        var user = UserMessage.from("time");
        var first = client.stream(new LlmClient.Request(p, profile, List.of(user), List.of(tool), ReasoningEffort.LOW),
                s -> {}, s -> {}).message();
        var reply = ToolExecutionResultMessage.from(first.toolExecutionRequests().getFirst(), "12:34");
        for (var effort : List.of(ReasoningEffort.LOW, ReasoningEffort.OFF)) {
            client.stream(new LlmClient.Request(p, profile, List.of(user, first, reply), List.of(tool), effort),
                    s -> {}, s -> {});
        }
        var second = bodies.get(1);
        assertThat(second.path("max_tokens").asInt()).isEqualTo(8192);
        assertThat(second.at("/thinking/type").asText()).isEqualTo("enabled");
        assertThat(second.path("reasoning_effort").asText()).isEqualTo("low");
        assertThat(second.at("/messages/1/reasoning_content").asText()).isEqualTo("sample");
        assertThat(second.at("/messages/1/tool_calls/0/id").asText()).isEqualTo("call1");
        assertThat(second.at("/messages/2/tool_call_id").asText()).isEqualTo("call1");
        assertThat(bodies.getLast().at("/thinking/type").asText()).isEqualTo("disabled");
        assertThat(bodies.getLast().toString()).doesNotContain("reasoning_content", "reasoning_effort");
    }

    @ParameterizedTest
    @CsvSource({"400,false,参数", "401,false,密钥", "402,false,额度", "429,true,频繁", "503,true,异常"})
    void classifiesHttpErrorsWithoutResponseBody(int status, boolean retry, String expected) {
        var p = config(ProviderType.DEEPSEEK);
        credentials.save(p, new ProviderCredentials.Secrets("sk-fake", Map.of()));
        http.createContext("/v1/chat/completions", ex -> {
            byte[] bytes = "{\"error\":{\"message\":\"bad reasoning_content sk-fake private\"}}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        var req = new LlmClient.Request(p, registry.resolve(p, "deepseek-chat"), List.of(UserMessage.from("a")), List.of());
        assertThatThrownBy(() -> new LangChain4jLlmClient(credentials).stream(req, s -> {}, s -> {}))
                .isInstanceOfSatisfying(ModelFailure.class, failure -> {
                    assertThat(failure.getMessage()).contains(expected).doesNotContain("private", "sk-fake");
                    assertThat(failure.httpStatus()).isEqualTo(status);
                    assertThat(failure.retryable()).isEqualTo(retry);
                    assertThat(failure.getCause()).isNull();
                });
    }

    @Test void localAndSubscriptionModelsDoNotRequireAnApiKey() {
        var auth = new AtomicReference<String>();
        var extra = new AtomicReference<String>();
        http.createContext("/v1/chat/completions", ex -> {
            auth.set(ex.getRequestHeaders().getFirst("Authorization"));
            extra.set(ex.getRequestHeaders().getFirst("X-Subscription"));
            byte[] bytes = """
                    {"choices":[{"index":0,"message":{"role":"assistant","content":"<think>x</think>ok"},"finish_reason":"stop"}]}
                    """.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        var client = new LangChain4jLlmClient(credentials);
        var local = config(ProviderType.OLLAMA);
        var proxy = new ProviderConfig("proxy", "proxy", ProviderType.CUSTOM, AuthMode.SUBSCRIPTION_PROXY,
                local.baseUrl(), "model", Map.of(), null, true, false);
        credentials.save(proxy, new ProviderCredentials.Secrets("", Map.of("X-Subscription", "test")));
        for (var p : List.of(local, proxy)) {
            assertThat(client.complete(new LlmClient.Request(p, registry.resolve(p, null),
                    List.of(UserMessage.from("hello")), List.of()))).isEqualTo("ok");
            assertThat(auth.get()).isNull();
        }
        assertThat(extra.get()).isEqualTo("test");
    }
}
