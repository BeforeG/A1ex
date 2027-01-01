package io.a1ex.server.service;

import io.a1ex.common.util.Ids;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.DataDirectoryLayout;
import io.a1ex.storage.SqliteDatabase;
import io.a1ex.storage.repo.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class BackupExporter {
    private final SqliteDatabase db;
    private final DataDirectoryLayout paths;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final MemoryRepository memories;
    private final UserProfileRepository profile;
    private final PlanRepository plans;
    private final AlarmRepository alarms;

    public BackupExporter(SqliteDatabase db, DataDirectoryLayout paths, ConversationRepository conversations,
                          MessageRepository messages, MemoryRepository memories, UserProfileRepository profile,
                          PlanRepository plans, AlarmRepository alarms) {
        this.db = db;
        this.paths = paths;
        this.conversations = conversations;
        this.messages = messages;
        this.memories = memories;
        this.profile = profile;
        this.plans = plans;
        this.alarms = alarms;
    }

    public Path export() throws IOException {
        var snapshot = db.transaction(() -> Map.of(
                "conversations", conversations.list(), "messages", messages.list(), "memories", memories.list(),
                "profile", profile.list(), "plans", plans.list(), "planItems", plans.listItems(), "alarms", alarms.list()));
        Path directory = paths.exports();
        if (!directory.toRealPath().equals(directory)) throw new IOException("Unsafe export directory");
        Path tmp = Files.createTempFile(directory, ".export-", ".tmp");
        try {
            try (var out = new ZipOutputStream(Files.newOutputStream(tmp))) {
                for (var entry : snapshot.entrySet()) {
                    out.putNextEntry(new ZipEntry(entry.getKey() + ".json"));
                    out.write(JsonCodec.write(entry.getValue()).getBytes(StandardCharsets.UTF_8));
                    out.closeEntry();
                }
            }
            return Files.move(tmp, directory.resolve("a1ex-" + Ids.next() + ".zip"), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
