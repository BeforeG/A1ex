package io.a1ex.server;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import io.a1ex.llm.LlmClient;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.http.MediaType.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"a1ex.rag.embedding=hashed", "a1ex.approval-heartbeat=25ms"})
@AutoConfigureMockMvc
@DirtiesContext
class AgentApiIntegrationTest {
    @TestConfiguration
    static class FakeModel {
        @Bean @Primary LlmClient offlineModel() {
            return (r, text, thinking) -> {
                if (r.profile().modelId().equals("http-error")) {
                    throw new dev.langchain4j.exception.HttpException(429, "sk-test raw-private-body");
                }
                if (!r.tools().isEmpty() && !(r.messages().getLast() instanceof ToolExecutionResultMessage)) {
                    if (r.profile().modelId().equals("schedule-demo")) {
                        var request = ToolExecutionRequest.builder().name("manage_schedule").id("schedule").arguments("""
                                {"action":"create","name":"Morning","prompt":"Agenda","cronExpression":"15 7 * * 1-5"}
                                """).build();
                        return new LlmClient.Result(AiMessage.from(List.of(request)), 8, 3);
                    }
                    var request = ToolExecutionRequest.builder().name("write_file").id("call")
                            .arguments("{\"path\":\"out.txt\",\"content\":\"ok\"}").build();
                    return new LlmClient.Result(AiMessage.from(List.of(request)), 8, 3);
                }
                thinking.accept("checking");
                text.accept("answer");
                return new LlmClient.Result(AiMessage.from("answer"), 4, 2);
            };
        }
    }

    static final String API = "/api/v1/";
    @TempDir static Path root;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("a1ex.data-dir", () -> root.toString());
    }

    JsonNode result(RequestBuilder request, int status) throws Exception {
        var response = mvc.perform(request).andExpect(status().is(status)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    String create(String path, Object body) throws Exception {
        return result(post(API + path).contentType(APPLICATION_JSON).content(json.writeValueAsBytes(body)), 201)
                .get("id").asText();
    }

    MvcResult start(String conversation, boolean tools) throws Exception {
        return mvc.perform(post(API + "conversations/" + conversation + "/messages/stream")
                .contentType(APPLICATION_JSON).accept(TEXT_EVENT_STREAM)
                .content(json.writeValueAsBytes(Map.of("content", "hi", "enableTools", tools))))
                .andExpect(request().asyncStarted()).andReturn();
    }

    JsonNode pending() throws Exception {
        long timeout = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < timeout) {
            var list = result(get(API + "approvals/pending"), 200).get("items");
            if (!list.isEmpty()) return list.get(0);
            Thread.sleep(20);
        }
        throw new AssertionError("Approval did not arrive");
    }

    String finish(MvcResult stream) throws Exception {
        stream.getAsyncResult(5000);
        return mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(TEXT_EVENT_STREAM))
                .andReturn().getResponse().getContentAsString();
    }

    @Test void conversationCrudStreamAndManualCompaction() throws Exception {
        String id = create("conversations", Map.of("title", "demo"));
        String path = API + "conversations/" + id;
        var noOp = result(post(path + "/compact"), 200);
        assertThat(noOp.get("summaryText").asText()).isEmpty();
        assertThat(noOp.get("compactedMessages").asInt()).isZero();
        var updated = result(patch(path).contentType(APPLICATION_JSON).content("{\"title\":\"new\"}"), 200);
        assertThat(updated.get("title").asText()).isEqualTo("new");
        assertThat(finish(start(id, false))).contains("event:run_started", "event:thinking", "event:token", "event:done");
        var detail = result(get(path), 200);
        assertThat(detail.get("messages").size()).isEqualTo(2);
        assertThat(detail.get("contextWindow").asInt()).isEqualTo(65536);
        assertThat(result(post(path + "/compact"), 200).get("compactedMessages").asInt()).isOne();
        assertThat(result(get(path), 200).get("summaryText").asText()).isEqualTo("answer");
        result(patch(path).contentType(APPLICATION_JSON).content("{\"archived\":true}"), 200);
        mvc.perform(get(API + "conversations?archived=true")).andExpect(jsonPath("$.items[*].id", hasItem(id)));
        mvc.perform(delete(path)).andExpect(status().isNoContent());
        mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test void approvalResumesSseAndPersistsToolTrace(@TempDir Path workspace) throws Exception {
        String w = create("workspaces", Map.of("name", "test", "rootPath", workspace.toString()));
        String id = create("conversations", Map.of("workspaceId", w));
        var stream = start(id, true);
        var approval = pending();
        assertThat(approval.get("conversationId").asText()).isEqualTo(id);
        assertThat(workspace.resolve("out.txt")).doesNotExist();
        String decision = API + "approvals/" + approval.get("id").asText() + "/decision";
        result(post(decision).contentType(APPLICATION_JSON).content("{\"approved\":true}"), 200);
        assertThat(finish(stream)).contains("event:tool_call_start", "event:approval_required",
                "event:tool_call_result", "event:done");
        assertThat(workspace.resolve("out.txt")).hasContent("ok");
        var detail = result(get(API + "conversations/" + id), 200);
        assertThat(detail.at("/messages/1/toolCalls/0/success").asBoolean()).isTrue();
        result(post(decision).contentType(APPLICATION_JSON).content("{\"approved\":false}"), 404);
    }

    @Test void composerOverridesApplyOnlyToThisTurn(@TempDir Path workspace) throws Exception {
        String w = create("workspaces", Map.of("name", "controls", "rootPath", workspace.toString()));
        String id = create("conversations", Map.of("workspaceId", w, "modelId", "deepseek-flash",
                "approvalPolicy", "READ_ONLY", "reasoningEffort", "OFF"));
        String path = API + "conversations/" + id;
        var stream = mvc.perform(post(path + "/messages/stream").contentType(APPLICATION_JSON).accept(TEXT_EVENT_STREAM)
                .content("""
                        {"content":"test","clientRequestId":"my-run","approvalPolicy":"FULL_AUTO","reasoningEffort":"LOW"}
                        """)).andExpect(request().asyncStarted()).andReturn();
        assertThat(stream.getResponse().getHeader("X-Run-Id")).isEqualTo("my-run");
        assertThat(finish(stream)).contains("\"approvalPolicy\":\"FULL_AUTO\"", "\"reasoningEffort\":\"LOW\"",
                "\"approvalWaitMs\":0", "event:done").doesNotContain("event:approval_required");
        assertThat(workspace.resolve("out.txt")).hasContent("ok");
        var unchanged = result(get(path), 200);
        assertThat(unchanged.get("approvalPolicy").asText()).isEqualTo("READ_ONLY");
        assertThat(unchanged.get("reasoningEffort").asText()).isEqualTo("OFF");
        var changed = result(patch(path).contentType(APPLICATION_JSON)
                .content("{\"approvalPolicy\":null,\"modelId\":\"deepseek-chat\"}"), 200);
        assertThat(changed.get("approvalPolicy").isNull()).isTrue();
        assertThat(changed.get("reasoningEffort").isNull()).isTrue();
        result(patch(path).contentType(APPLICATION_JSON).content("{\"reasoningEffort\":\"LOW\"}"), 400);
        result(patch(path).contentType(APPLICATION_JSON).content("{\"approvalPolicy\":\"invalid\"}"), 400);
    }

    @Test void scheduleToolRunsThroughChatWithoutWorkspaceAndPersistsNextExecution() throws Exception {
        String id = create("conversations", Map.of("approvalPolicy", "FULL_AUTO", "modelId", "schedule-demo"));
        assertThat(finish(start(id, true))).contains("manage_schedule", "nextRunAt", "zoneId", "event:done")
                .doesNotContain("event:approval_required", "event:error");
        var task = result(get(API + "schedules"), 200).at("/items/0");
        assertThat(task.path("cronExpression").asText()).isEqualTo("0 15 7 * * 1-5");
        assertThat(task.path("nextRunAt").isTextual()).isTrue();
        mvc.perform(delete(API + "schedules/" + task.path("id").asText())).andExpect(status().isNoContent());
    }

    @Test void readOnlySkipsAutomaticMemoryWritesAndFullAutoAllowsThem() throws Exception {
        var id = create("conversations", Map.of("approvalPolicy", "READ_ONLY"));
        for (String mode : List.of("READ_ONLY", "FULL_AUTO")) {
            var stream = mvc.perform(post(API + "conversations/" + id + "/messages/stream")
                    .contentType(APPLICATION_JSON).accept(TEXT_EVENT_STREAM)
                    .content(json.writeValueAsBytes(Map.of("content", "I prefer mountain trails",
                            "enableTools", false, "approvalPolicy", mode))))
                    .andExpect(request().asyncStarted()).andReturn();
            String body = finish(stream);
            assertThat(body).contains("event:done");
            boolean learn = mode.equals("FULL_AUTO");
            assertThat(body.contains("event:memory_extracted")).isEqualTo(learn);
            var memories = result(get(API + "memories").param("q", "mountain trails"), 200);
            assertThat(memories.get("items").size()).isEqualTo(learn ? 1 : 0);
        }
    }

    @Test void httpStatusAndStageReachSseWithoutBody() throws Exception {
        String id = create("conversations", Map.of("modelId", "http-error"));
        assertThat(finish(start(id, false))).contains("event:error", "\"httpStatus\":429", "\"stage\":\"LLM\"",
                "\"retryable\":true").doesNotContain("raw-private-body", "sk-test");
    }

    @Test void cancelRunUnblocksApproval() throws Exception {
        String id = create("conversations", Map.of());
        var stream = start(id, true);
        var approval = pending();
        var notifications = mvc.perform(get(API + "events/notifications").accept(TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted()).andReturn();
        var run = approval.get("runId").asText();
        assertThat(stream.getResponse().getHeader("X-Run-Id")).isEqualTo(run);
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (!stream.getResponse().getContentAsString().contains(":ping") && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(stream.getResponse().getContentAsString()).contains(":ping");
        result(post(API + "runs/" + run + "/cancel"), 200);
        assertThat(result(get(API + "approvals/pending"), 200).get("total").asInt()).isZero();
        assertThat(notifications.getResponse().getContentAsString()).contains("event:approval_resolved",
                "\"status\":\"CANCELLED\"", "\"resolvedAt\"", approval.get("id").asText(), id, run);
        notifications.getRequest().getAsyncContext().complete();
        result(post(API + "approvals/" + approval.get("id").asText() + "/decision")
                .contentType(APPLICATION_JSON).content("{\"approved\":true}"), 404);
        assertThat(finish(stream)).contains("event:error", "CANCELLED").doesNotContain("event:done");
        assertThat(result(get(API + "approvals/pending"), 200).get("total").asInt()).isZero();
    }

    @Test void workspaceTreeReadsAndWritesWithBackup(@TempDir Path dir) throws Exception {
        String w = create("workspaces", Map.of("name", "folder", "rootPath", dir.toString()));
        String route = API + "workspaces/" + w;
        Files.writeString(dir.resolve("a.txt"), "before");
        var saved = result(put(route + "/file").contentType(APPLICATION_JSON)
                .content("{\"path\":\"a.txt\",\"content\":\"after\"}"), 200);
        assertThat(root.resolve("snapshots").resolve(saved.get("snapshotId").asText())).hasContent("before");
        assertThat(result(get(route + "/tree"), 200).at("/items/0/path").asText()).isEqualTo("a.txt");
        assertThat(result(get(route + "/file").param("path", "a.txt"), 200).get("content").asText()).isEqualTo("after");
        mvc.perform(get(route + "/file").param("path", "../secret")).andExpect(status().isForbidden());
    }

    @Test void snapshotHistoryAndRollbackAreScopedAndReversible(@TempDir Path dir) throws Exception {
        var original = Files.writeString(dir.resolve("demo.txt"), "原文");
        String owner = create("workspaces", Map.of("name", "one", "rootPath", dir.toString()));
        String other = create("workspaces", Map.of("name", "two", "rootPath", Files.createDirectory(dir.resolve("two")).toString()));
        String base = API + "workspaces/" + owner;
        String history = base + "/snapshots";
        var saved = result(put(base + "/file").contentType(APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("path", "demo.txt", "content", "after"))), 200);
        String id = saved.get("snapshotPath").asText();
        var snapshot = result(get(history).param("path", "./demo.txt"), 200).at("/items/0");
        assertThat(snapshot.get("id").asText()).isEqualTo(id);
        assertThat(snapshot.get("sizeBytes").asLong()).isEqualTo(6);
        assertThat(snapshot.get("createdAt").isTextual()).isTrue();
        assertThat(result(get(history).param("path", "other.txt"), 200).get("items").isEmpty()).isTrue();
        mvc.perform(get(history).param("path", "../escape")).andExpect(status().isForbidden());
        mvc.perform(post(API + "workspaces/" + other + "/snapshots/" + id + "/restore"))
                .andExpect(status().isNotFound());
        var rollback = result(post(history + "/" + id + "/restore"), 200);
        assertThat(original).hasContent("原文");
        assertThat(rollback.get("path").asText()).isEqualTo("demo.txt");
        assertThat(rollback.get("restoredFrom").asText()).isEqualTo(id);
        String backup = rollback.get("backupSnapshotId").asText();
        assertThat(result(get(history), 200).at("/items/0/id").asText()).isEqualTo(backup);
        result(post(history + "/" + backup + "/restore"), 200);
        assertThat(original).hasContent("after");
    }

    @Test void registryAndCliManagement() throws Exception {
        mvc.perform(get(API + "tools")).andExpect(jsonPath("$.items[*].name", hasItem("manage_schedule")));
        String id = create("cli-tools", Map.of("name", "version", "commandTemplate", "java -version"));
        mvc.perform(get(API + "cli-tools")).andExpect(jsonPath("$.items[*].id", hasItem(id)));
        mvc.perform(get(API + "tools")).andExpect(jsonPath("$.items[*].name", hasItem("version")));
        var updated = result(patch(API + "tools/version").contentType(APPLICATION_JSON).content("{\"enabled\":false}"), 200);
        assertThat(updated.get("enabled").asBoolean()).isFalse();
        assertThat(updated.get("source").asText()).isEqualTo("cli");
        assertThat(result(get(API + "cli-tools"), 200).at("/items/0/enabled").asBoolean()).isFalse();
        mvc.perform(delete(API + "cli-tools/" + id)).andExpect(status().isNoContent());
    }

    @Test void changingProviderOriginNeverForwardsOldKeyOrHeaders() throws Exception {
        var body = json.createObjectNode().put("displayName", "proxy").put("providerType", "CUSTOM")
                .put("authMode", "API_KEY").put("baseUrl", "https://example.org/v1").put("defaultModel", "model")
                .put("apiKey", "sk-private-123456");
        body.putObject("extraHeaders").put("X-Key", "header-private");
        String url = API + "providers/proxy";
        result(put(url).contentType(APPLICATION_JSON).content(body.toString()), 200);
        body.remove("apiKey");
        body.remove("extraHeaders");
        body.put("baseUrl", "https://example.com/v1");
        var changed = result(put(url).contentType(APPLICATION_JSON).content(body.toString()), 200);
        assertThat(changed.path("hasApiKey").asBoolean()).isFalse();
        assertThat(changed.get("extraHeaders").isEmpty()).isTrue();
    }

    @Test void providerDiscoveryAndMcpManagementUseOnlyLocalStubs() throws Exception {
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/", ex -> {
            byte[] bytes;
            if (ex.getRequestURI().getPath().equals("/api/tags")) {
                bytes = json.writeValueAsBytes(Map.of("models", List.of(Map.of("name", "local:demo"))));
            } else {
                var rpc = json.readTree(ex.getRequestBody());
                bytes = json.writeValueAsBytes(Map.of("jsonrpc", "2.0", "id", rpc.path("id").asInt(),
                        "result", Map.of("tools", List.of(Map.of("name", "demo")))));
            }
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        http.start();
        try {
            String url = "http://127.0.0.1:" + http.getAddress().getPort();
            result(put(API + "providers/ollama").contentType(APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("baseUrl", url, "displayName", "Local", "authMode", "LOCAL_NONE",
                            "providerType", "OLLAMA", "defaultModel", "qwen3:8b"))), 200);
            assertThat(result(post(API + "providers/ollama/test"), 200).get("ok").asBoolean()).isTrue();
            mvc.perform(get(API + "providers/models")).andExpect(jsonPath("$.items[*].modelId", hasItem("local:demo")));
            String id = create("mcp/servers", Map.of("name", "test", "transport", "SSE", "url", url + "/mcp",
                    "env", Map.of("KEY", "private-credential")));
            assertThat(result(get(API + "mcp/servers"), 200).toString()).doesNotContain("private-credential");
            var sync = result(post(API + "mcp/servers/" + id + "/sync"), 200);
            assertThat(sync.get("status").asText()).isEqualTo("READY");
            assertThat(sync.at("/tools/0/name").asText()).isEqualTo("demo");
            assertThat(sync.get("args").isArray()).isTrue();
            mvc.perform(get(API + "tools")).andExpect(jsonPath("$.items[*].name", hasItem("mcp_test_demo")));
            mvc.perform(delete(API + "mcp/servers/" + id)).andExpect(status().isNoContent());
        } finally {
            http.stop(0);
        }
    }
}
