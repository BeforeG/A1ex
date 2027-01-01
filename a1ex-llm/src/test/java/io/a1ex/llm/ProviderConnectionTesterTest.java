package io.a1ex.llm;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.message.UserMessage;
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
