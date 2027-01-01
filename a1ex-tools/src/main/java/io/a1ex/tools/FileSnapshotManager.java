package io.a1ex.tools;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.a1ex.common.error.*;
import io.a1ex.storage.repo.FileSnapshotRepository;
import io.a1ex.storage.repo.FileSnapshotRepository.Snapshot;
import io.a1ex.common.util.Ids;
import io.a1ex.storage.DataDirectoryLayout;
import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

import static io.a1ex.tools.WorkspacePathGuard.resolve;

public final class FileSnapshotManager {
    public record Change(String path, String snapshotId, String preview) {
        @JsonProperty @JsonInclude(JsonInclude.Include.NON_NULL)
        public String snapshotPath() { return snapshotId; }
    }
    public record Restoration(String path, String restoredFrom,
                              @JsonInclude(JsonInclude.Include.NON_NULL) String backupSnapshotId) {}
    public record Node(String path, String name, boolean directory, long size, List<Node> children) {}
    private final Path snapshots;
    private final FileSnapshotRepository history;
    private static final int MAX_BYTES = 1024 * 1024;
    private static final Set<String> SKIP = Set.of(".git", "node_modules", "target", ".a1ex");

    public FileSnapshotManager(DataDirectoryLayout layout, FileSnapshotRepository history) {
        this.history = history;
        snapshots = layout.snapshots();
    }

    public String read(Path root, String path) throws IOException {
        Path file = resolve(root, path);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new ResourceNotFoundException("File not found");
        if (Files.size(file) > MAX_BYTES) throw new ValidationException("File exceeds 1 MiB");
        return Files.readString(file);
    }

    public synchronized Change write(Path root, String path, String content) throws IOException {
        if (content == null) throw new ValidationException("Missing content");
        String id = replace(root, path, content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new Change(path, id, content.substring(0, Math.min(500, content.length())));
    }

    private String replace(Path root, String path, byte[] content) throws IOException {
        if (content.length > MAX_BYTES) {
            throw new ValidationException("Missing content or file exceeds 1 MiB");
        }
        Path file = resolve(root, path);
        if (Files.isDirectory(file)) throw new ValidationException("Expected a file");
        Files.createDirectories(file.getParent());
        resolve(root, path);
        String id = null;
        if (Files.exists(file)) {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) throw new ValidationException("Unsafe file");
            var now = Instant.now();
            id = now.toEpochMilli() + "-" + Ids.next() + ".bak";
            Path backup = resolve(snapshots, id);
            Files.copy(file, backup);
            try {
                history.save(root, new Snapshot(id, relative(root, file), now, Files.size(backup)));
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(backup);
                throw e;
            }
        }
        var tmp = Files.createTempFile(file.getParent(), ".a1ex-", ".tmp");
        try {
            Files.write(tmp, content);
            Files.move(tmp, resolve(root, path), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return id;
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    public List<Snapshot> list(Path root, String path) {
        Path target = resolve(root, path == null ? "" : path);
        return history.list(root, target.equals(root) ? null : relative(root, target));
    }

    public synchronized Restoration restore(Path root, String snapshotId) throws IOException {
        if (snapshotId == null || !snapshotId.matches("[0-9]+-[A-Za-z0-9_-]+\\.bak")) {
            throw new ValidationException("Invalid snapshot");
        }
        var snapshot = history.find(root, snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));
        resolve(root, snapshot.path());
        Path backup = resolve(snapshots, snapshot.id());
        if (!Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS)) {
            throw new ResourceNotFoundException("Snapshot file missing");
        }
        try (var input = Files.newInputStream(backup, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length != snapshot.sizeBytes()) throw new ValidationException("Damaged snapshot");
            return new Restoration(snapshot.path(), snapshot.id(), replace(root, snapshot.path(), bytes));
        }
    }

    public synchronized Change patch(Path root, String path, String old, String replacement, int start, int end)
            throws IOException {
        String text = read(root, path);
        int from;
        int to;
        if (old != null && !old.isEmpty()) {
            from = text.indexOf(old);
            if (from < 0 || from != text.lastIndexOf(old)) throw new ValidationException("Expected exactly one match");
            to = from + old.length();
        } else {
            var lines = text.lines().toList();
            if (start < 1 || end < start || end > lines.size()) throw new ValidationException("Invalid line range");
            var matcher = java.util.regex.Pattern.compile("(?m)^.*$").matcher(text);
            from = to = 0;
            for (int i = 1; i <= end; i++) {
                if (!matcher.find()) throw new ValidationException("Invalid line range");
                if (i == start) from = matcher.start();
                to = matcher.end();
            }
        }
        var change = write(root, path, text.substring(0, from) + replacement + text.substring(to));
        String preview = "- " + text.substring(from, Math.min(from + 250, to))
                + "\n+ " + replacement.substring(0, Math.min(250, replacement.length()));
        return new Change(path, change.snapshotId(), preview);
    }

    public List<Node> tree(Path root, String path, int depth) throws IOException {
        if (depth < 1 || depth > 12) throw new ValidationException("Depth must be 1 to 12");
        return visit(root, resolve(root, path), depth, new int[]{2000});
    }

    private List<Node> visit(Path root, Path dir, int depth, int[] remaining) throws IOException {
        if (!Files.isDirectory(dir)) throw new ResourceNotFoundException("Directory not found");
        var nodes = new ArrayList<Node>();
        try (Stream<Path> entries = Files.list(dir)) {
            for (Path child : entries.limit(2000).sorted().toList()) {
                if (remaining[0] <= 0) break;
                String name = child.getFileName().toString();
                if (SKIP.contains(name)) continue;
                String relative = root.relativize(child).toString().replace('\\', '/');
                try {
                    resolve(root, relative);
                } catch (SecurityViolationException e) {
                    continue;
                }
                remaining[0]--;
                boolean folder = Files.isDirectory(child);
                nodes.add(new Node(relative, name, folder, folder ? 0 : Files.size(child),
                        folder && depth > 1 ? visit(root, child, depth - 1, remaining) : List.of()));
            }
        }
        return nodes;
    }
}
