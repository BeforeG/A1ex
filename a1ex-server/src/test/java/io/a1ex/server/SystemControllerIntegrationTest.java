package io.a1ex.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.a1ex.common.model.*;
import io.a1ex.server.service.SseStreams;
import io.a1ex.storage.repo.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "a1ex.rag.embedding=hashed")
@AutoConfigureMockMvc
@DirtiesContext
class SystemControllerIntegrationTest {
    @TempDir static Path root;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UsageStatRepository usage;
    @Autowired AuditLogRepository audit;
    @Autowired AlarmRepository alarms;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("a1ex.data-dir", () -> root.toString());
    }

    @Test
    @DirtiesContext
    void closingRefusesBothSseChannelsWithJsonErrors(@Autowired SseStreams streams) throws Exception {
        streams.shutdown();
        streams.shutdown();
        mvc.perform(get("/api/v1/events/notifications").accept("text/event-stream"))
                .andExpect(status().isServiceUnavailable()).andExpect(request().asyncNotStarted())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        mvc.perform(post("/api/v1/conversations/unused/messages/stream").accept("text/event-stream")
                        .contentType("application/json").content("{\"content\":\"late request\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(request().asyncNotStarted())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    @Test
    void healthReportsLiveStorageAndRuntime() throws Exception {
        mvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("a1ex"))
                .andExpect(jsonPath("$.instanceId").isNotEmpty())
                .andExpect(jsonPath("$.shutdownToken").doesNotExist())
                .andExpect(jsonPath("$.version").value("1.0.0")).andExpect(jsonPath("$.javaVersion").isString())
                .andExpect(jsonPath("$.dataDir").value(root.toRealPath().toString()))
                .andExpect(jsonPath("$.embeddingEngine").value("hashed"))
                .andExpect(jsonPath("$.dbStatus").value("OK"))
                .andExpect(jsonPath("$.activeProvider").value("deepseek"))
                .andExpect(jsonPath("$.uptimeSeconds").isNumber());
        assertThat(root.resolve("a1ex.db")).isRegularFile();
    }

    @Test
    void usageAndAuditReturnBoundedRedactedCollections() throws Exception {
        var delta = new UsageStat("kimi", "k2", LocalDate.of(2026, 1, 1), 5, 2, BigDecimal.ONE);
        usage.add(delta);
        usage.add(delta);
        mvc.perform(get("/api/v1/system/usage")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].promptTokens").value(10))
                .andExpect(jsonPath("$.items[0].estimatedCostUsd").value(2))
                .andExpect(jsonPath("$.items[0].estimatedCost").value(2));
        audit.save(new AuditLogEntry("old", "a", "r", "old", true, Instant.EPOCH));
        audit.save(new AuditLogEntry("new", "a", "r", "Bearer private-token", true, Instant.EPOCH.plusSeconds(1)));
        mvc.perform(get("/api/v1/system/audit?limit=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value("new"))
                .andExpect(jsonPath("$.items[0].category").value("tool"))
                .andExpect(jsonPath("$.items[0].target").value("r"))
                .andExpect(jsonPath("$.items[0].detailJson").isString())
                .andExpect(jsonPath("$.items[0].outcome").value("SUCCESS"))
                .andExpect(content().string(not(containsString("private-token"))));
    }

    @Test
    void shutdownRejectsMissingOrCrossOriginCredentials() throws Exception {
        mvc.perform(post("/api/v1/system/shutdown").header("Host", "localhost"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/system/shutdown").header("Host", "localhost")
                        .header("Origin", "http://localhost:5173"))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidLimitAndUnknownRoutesUseErrorEnvelope() throws Exception {
        for (var bad : new String[]{"-1", "0", "1001", "oops"}) {
            mvc.perform(get("/api/v1/system/audit").param("limit", bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.details").isMap()).andExpect(jsonPath("$.message").isString())
                    .andExpect(jsonPath("$.timestamp").isString()).andExpect(jsonPath("$.trace").doesNotExist());
        }
        mvc.perform(get("/api/v1/unknown")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void backupContainsOnlyAllowedJsonFilesAndRealData() throws Exception {
        alarms.save(new Alarm("a", "Morning", Instant.EPOCH, null, null, null, "ACTIVE"));
        var result = mvc.perform(post("/api/v1/system/export")).andExpect(status().isOk()).andReturn();
        Path archive = Path.of(json.readTree(result.getResponse().getContentAsByteArray()).get("path").asText());
        assertThat(archive.getParent()).isEqualTo(root.toRealPath().resolve("exports"));
        try (var zip = new ZipFile(archive.toFile())) {
            assertThat(zip.stream().map(e -> e.getName())).containsExactlyInAnyOrder("conversations.json",
                    "messages.json", "memories.json", "profile.json", "plans.json", "planItems.json", "alarms.json");
            var data = json.readTree(zip.getInputStream(zip.getEntry("alarms.json")));
            assertThat(data.get(0).get("title").asText()).isEqualTo("Morning");
        }
    }

    @Test
    void corsAllowsOnlyLocalDevOrigins() throws Exception {
        for (String origin : new String[]{"http://localhost:5173", "http://127.0.0.1:5173"}) {
            mvc.perform(options("/api/v1/system/health").header("Origin", origin)
                            .header("Access-Control-Request-Method", "GET"))
                    .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", origin));
        }
        mvc.perform(get("/api/v1/system/health").header("Origin", "https://example.org"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
