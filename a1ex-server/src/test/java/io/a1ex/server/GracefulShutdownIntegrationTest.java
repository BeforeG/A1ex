package io.a1ex.server;

import com.fasterxml.jackson.databind.JsonNode;
import io.a1ex.agent.AgentHarnessService;
import io.a1ex.common.model.ApprovalStatus;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.DataDirectoryLayout;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.ScheduledTaskRepository;
import io.a1ex.storage.repo.ToolApprovalRepository;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;

import static java.net.http.HttpRequest.BodyPublishers.*;
import static java.net.http.HttpResponse.BodyHandlers.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class GracefulShutdownIntegrationTest {
    private URI base;

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(5));
    }

    private HttpResponse<String> shutdown(HttpClient client, String instanceId) throws Exception {
        return client.send(request("system/shutdown").POST(noBody())
                .header("X-A1ex-Shutdown-Token", "test-launcher")
                .header("X-A1ex-Instance-Id", instanceId).build(), ofString());
    }

    private BufferedReader stream(HttpClient client, HttpRequest request) throws Exception {
        var response = client.send(request, ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        return new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
    }

    @ParameterizedTest(name = "drains open SSE and pending approval, via HTTP = {0}")
    @ValueSource(booleans = {true, false})
    @Timeout(30)
    void drainsBeforeTomcatWaits(boolean viaHttp, @TempDir Path root) throws Exception {
        var app = new SpringApplication(A1exApplication.class, AgentApiIntegrationTest.FakeModel.class);
        app.setRegisterShutdownHook(false);
        try (var context = app.run("--server.port=0", "--a1ex.data-dir=" + root, "--a1ex.rag.embedding=hashed",
                     "--a1ex.scheduler.interval=0s", "--a1ex.shutdown-token=test-launcher",
                     "--spring.lifecycle.timeout-per-shutdown-phase=10s");
             var client = HttpClient.newHttpClient()) {
            var agent = context.getBean(AgentHarnessService.class);
            var approvals = context.getBean(ToolApprovalRepository.class);
            var port = context.getEnvironment().getRequiredProperty("local.server.port");
            base = URI.create("http://127.0.0.1:" + port + "/api/v1/");
            var health = client.send(request("system/health").build(), ofString());
            String instance = JsonCodec.read(health.body(), JsonNode.class).get("instanceId").asText();
            var create = client.send(request("conversations").header("Content-Type", "application/json")
                    .POST(ofString("{\"modelId\":\"schedule-demo\"}")).build(), ofString());
            String chat = JsonCodec.read(create.body(), JsonNode.class).get("id").asText();
            var notifications = request("events/notifications").header("Accept", "text/event-stream").build();
            var turn = request("conversations/" + chat + "/messages/stream")
                    .header("Content-Type", "application/json").header("Accept", "text/event-stream")
                    .POST(ofString("{\"content\":\"create schedule\",\"clientRequestId\":\"shutdown-run\"}")).build();
            try (var events = stream(client, notifications);
                 var run = stream(client, turn)) {
                // Wait for both HTTP clients to see the approval, not just for the database insert.
                assertThat(events.readLine()).isEqualTo(":connected");
                assertThat(events.lines().anyMatch("event:approval"::equals)).isTrue();
                assertThat(run.lines().anyMatch("event:approval_required"::equals)).isTrue();
                assertThat(shutdown(client, "different-process").statusCode()).isEqualTo(403);
                assertThat(approvals.pending()).singleElement().satisfies(a -> assertThat(a.runId()).isEqualTo("shutdown-run"));
                long started = System.nanoTime();
                if (viaHttp) {
                    var response = shutdown(client, instance);
                    assertThat(response.statusCode()).isEqualTo(202);
                    assertThat(response.body()).contains("SHUTTING_DOWN");
                } else {
                    context.close();
                }
                await().atMost(Duration.ofSeconds(4)).until(() -> !context.isActive());
                assertThat(events.lines().toList()).doesNotContain("event:approval_resolved");
                assertThat(String.join("\n", run.lines().toList()))
                        .contains("event:error", "CANCELLED").doesNotContain("event:done");
                assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4));
                assertThat(agent.busy(chat)).isFalse();
            }
        }
        // Reopen without starting ApprovalGate, which would otherwise repair stale pending rows.
        try (var db = new SqliteDatabase(new DataDirectoryLayout(root))) {
            assertThat(new ToolApprovalRepository(db).list()).singleElement().satisfies(row -> {
                assertThat(row.status()).isEqualTo(ApprovalStatus.CANCELLED);
                assertThat(row.resolvedAt()).isNotNull();
            });
            assertThat(new ScheduledTaskRepository(db).list()).isEmpty();
        }
    }
}
