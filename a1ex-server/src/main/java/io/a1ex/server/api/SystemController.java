package io.a1ex.server.api;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.error.SecurityViolationException;
import io.a1ex.common.util.Ids;
import io.a1ex.common.model.*;
import io.a1ex.rag.EmbeddingProvider;
import io.a1ex.storage.DataDirectoryLayout;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.*;
import io.a1ex.server.service.BackupExporter;
import io.a1ex.server.service.SseStreams;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.Map;
import java.util.Set;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/api/v1/system")
public class SystemController {
    private final String instanceId = Ids.next();
    private final String shutdownToken;
    private final EmbeddingProvider embeddings;
    private final DataDirectoryLayout paths;
    private final SqliteDatabase db;
    private final ProviderRepository providers;
    private final UsageStatRepository usage;
    private final AuditLogRepository audit;
    private final BackupExporter exporter;
    private final ConfigurableApplicationContext context;
    private final SseStreams streams;

    public SystemController(DataDirectoryLayout paths, SqliteDatabase db, ProviderRepository providers,
                            UsageStatRepository usage, AuditLogRepository audit, BackupExporter exporter,
                            ConfigurableApplicationContext context, EmbeddingProvider embeddings, SseStreams streams,
                            @Value("${a1ex.shutdown-token:${A1EX_SHUTDOWN_TOKEN:}}") String shutdownToken) {
        this.shutdownToken = shutdownToken;
        this.embeddings = embeddings;
        this.paths = paths;
        this.db = db;
        this.providers = providers;
        this.usage = usage;
        this.audit = audit;
        this.exporter = exporter;
        this.context = context;
        this.streams = streams;
    }

    public record Health(String status, String version, String javaVersion, String dataDir,
                         String dbStatus, String activeProvider, long uptimeSeconds, String embeddingEngine,
                         String service, String instanceId) {}

    @GetMapping("/health")
    Health health() {
        boolean ok = db.withConnection(c -> c.isValid(1));
        String provider = providers.findDefault().map(ProviderConfig::id).orElse(null);
        return new Health(ok ? "UP" : "DOWN", "1.0.0", Runtime.version().toString(), paths.root().toString(),
                ok ? "OK" : "ERROR", provider, ManagementFactory.getRuntimeMXBean().getUptime() / 1000, embeddings.engineName(),
                "a1ex", instanceId);
    }

    @GetMapping("/usage")
    Items<UsageStat> usage() {
        return new Items<>(usage.list());
    }

    @GetMapping("/audit")
    Items<AuditLogEntry> audit(@RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > 1000) throw new ValidationException("Expected limit between 1 and 1000");
        return new Items<>(audit.recent(limit));
    }

    @PostMapping("/export")
    Map<String, String> export() throws IOException {
        return Map.of("path", exporter.export().toString());
    }

    @PostMapping("/shutdown")
    void shutdown(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!authorized(request)) throw new SecurityViolationException("Shutdown origin or instance not authorized");
        try {
            streams.shutdown();
            response.setStatus(HttpServletResponse.SC_ACCEPTED);
            response.setContentType("application/json");
            response.getWriter().write("{\"status\":\"SHUTTING_DOWN\"}");
            response.flushBuffer();
        } finally {
            // A disconnected launcher must not leave a half-stopped server behind.
            Thread.ofPlatform().name("a1ex-shutdown").start(context::close);
        }
    }

    boolean authorized(HttpServletRequest request) {
        if (!Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1").contains(request.getRemoteAddr())) return false;
        String host = request.getHeader("Host");
        int port = request.getLocalPort();
        String suffix = port == 80 ? "" : ":" + port;
        if (host == null || !Set.of("127.0.0.1" + suffix, "localhost" + suffix, "[::1]" + suffix).contains(host)) {
            return false;
        }
        String requestedInstance = request.getHeader("X-A1ex-Instance-Id");
        if (requestedInstance != null && !instanceId.equals(requestedInstance)) return false;
        String origin = request.getHeader("Origin");
        if (origin != null) return origin.equals("http://" + host);
        // A browser cannot substitute a launcher header for a mismatched Origin.
        if (request.getHeader("Sec-Fetch-Site") != null) return false;
        if (shutdownToken.isBlank()) return requestedInstance != null;
        String supplied = request.getHeader("X-A1ex-Shutdown-Token");
        return supplied != null && MessageDigest.isEqual(shutdownToken.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }
}
