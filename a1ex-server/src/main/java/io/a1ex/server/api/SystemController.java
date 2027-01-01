package io.a1ex.server.api;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.*;
import io.a1ex.rag.EmbeddingProvider;
import io.a1ex.storage.DataDirectoryLayout;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.*;
import io.a1ex.server.service.BackupExporter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/system")
public class SystemController {
    private final EmbeddingProvider embeddings;
    private final DataDirectoryLayout paths;
    private final SqliteDatabase db;
    private final ProviderRepository providers;
    private final UsageStatRepository usage;
    private final AuditLogRepository audit;
    private final BackupExporter exporter;
    private final ConfigurableApplicationContext context;

    public SystemController(DataDirectoryLayout paths, SqliteDatabase db, ProviderRepository providers,
                            UsageStatRepository usage, AuditLogRepository audit, BackupExporter exporter,
                            ConfigurableApplicationContext context, EmbeddingProvider embeddings) {
        this.embeddings = embeddings;
        this.paths = paths;
        this.db = db;
        this.providers = providers;
        this.usage = usage;
        this.audit = audit;
        this.exporter = exporter;
        this.context = context;
    }

    public record Health(String status, String version, String javaVersion, String dataDir,
                         String dbStatus, String activeProvider, long uptimeSeconds, String embeddingEngine) {}

    @GetMapping("/health")
    Health health() {
        boolean ok = db.withConnection(c -> c.isValid(1));
        String provider = providers.findDefault().map(ProviderConfig::id).orElse(null);
        return new Health(ok ? "UP" : "DOWN", "1.0.0", Runtime.version().toString(), paths.root().toString(),
                ok ? "OK" : "ERROR", provider, ManagementFactory.getRuntimeMXBean().getUptime() / 1000, embeddings.engineName());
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
    void shutdown(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_ACCEPTED);
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":\"SHUTTING_DOWN\"}");
        response.flushBuffer();
        Thread.ofPlatform().name("a1ex-shutdown").start(context::close);
    }
}
