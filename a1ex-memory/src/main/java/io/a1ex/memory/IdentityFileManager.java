package io.a1ex.memory;

import io.a1ex.common.error.*;
import io.a1ex.common.util.WorkspacePathGuard;
import io.a1ex.storage.DataDirectoryLayout;
import io.a1ex.storage.repo.WorkspaceRepository;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class IdentityFileManager {
    public record IdentityFiles(String soulMarkdown, String agentMarkdown, String userMarkdown, String workspaceAgentMarkdown) {}
    private final Path identity;
    private final WorkspaceRepository workspaces;

    public IdentityFileManager(DataDirectoryLayout paths, WorkspaceRepository workspaces) {
        identity = paths.identity();
        this.workspaces = workspaces;
        initialize("SOUL.md", "# 我的语气\n先听懂你在意什么，再一起找下一步。说话具体、平等，允许你随时改变主意。\n");
        initialize("AGENT.md", "# 协作习惯\n先核实事实，标出不确定的地方。写入、执行命令和对外操作都遵守审批规则。\n");
        initialize("USER.md", "# 关于我\n在这里记录我希望你记住的偏好、作息和目标。不同阶段可以有不同的答案。\n");
    }

    private void initialize(String name, String template) {
        var file = WorkspacePathGuard.resolve(identity, name);
        if (Files.notExists(file)) write(file, template);
    }

    private Path workspace(String id) {
        return Path.of(workspaces.find(id).orElseThrow(() -> new ResourceNotFoundException("Workspace not found")).rootPath());
    }

    private String read(Path dir, String name) {
        var file = WorkspacePathGuard.resolve(dir, name);
        try {
            if (Files.notExists(file)) return "";
            if (!Files.isRegularFile(file) || Files.size(file) > 65536) throw new ValidationException("Invalid identity file");
            return Files.readString(file);
        } catch (IOException e) {
            throw new A1exException(ErrorCode.STORAGE_ERROR, "Cannot read identity file", e);
        }
    }

    public IdentityFiles get(String workspaceId) {
        return new IdentityFiles(read(identity, "SOUL.md"), read(identity, "AGENT.md"), read(identity, "USER.md"),
                workspaceId == null ? null : read(workspace(workspaceId), "AGENT.md"));
    }

    public synchronized IdentityFiles save(String kind, String content, String workspaceId) {
        String key = kind.toUpperCase(Locale.ROOT);
        if (!Set.of("SOUL", "AGENT", "USER").contains(key) || workspaceId != null && !key.equals("AGENT")) {
            throw new ValidationException("Unknown identity file");
        }
        if (content == null || content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 65536) {
            throw new ValidationException("Expected content up to 64 KiB");
        }
        Path dir = workspaceId == null ? identity : workspace(workspaceId);
        write(WorkspacePathGuard.resolve(dir, key + ".md"), content);
        return get(workspaceId);
    }

    private void write(Path file, String text) {
        try {
            var tmp = Files.createTempFile(file.getParent(), ".identity-", ".tmp");
            try {
                Files.writeString(tmp, text);
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new A1exException(ErrorCode.STORAGE_ERROR, "Cannot write identity file", e);
        }
    }
}
