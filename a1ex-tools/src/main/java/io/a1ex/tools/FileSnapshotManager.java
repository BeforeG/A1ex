package io.a1ex.tools;

import io.a1ex.common.error.*;
import io.a1ex.common.util.Ids;
import io.a1ex.storage.DataDirectoryLayout;
import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

import static io.a1ex.tools.WorkspacePathGuard.resolve;

public final class FileSnapshotManager {
    public record Change(String path, String snapshotId, String preview) {}
    public record Node(String path, String name, boolean directory, long size, List<Node> children) {}
    private final Path snapshots;
    private static final int MAX_BYTES = 1024 * 1024;
    private static final Set<String> SKIP = Set.of(".git", "node_modules", "target", ".a1ex");

    public FileSnapshotManager(DataDirectoryLayout layout) {
        snapshots = layout.snapshots();
    }

    public String read(Path root, String path) throws IOException {
        Path file = resolve(root, path);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new ResourceNotFoundException("File not found");
        if (Files.size(file) > MAX_BYTES) throw new ValidationException("File exceeds 1 MiB");
        return Files.readString(file);
    }

    public synchronized Change write(Path root, String path, String content) throws IOException {
        if (content == null || content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new ValidationException("Missing content or file exceeds 1 MiB");
        }
        Path file = resolve(root, path);
        if (Files.isDirectory(file)) throw new ValidationException("Expected a file");
        Files.createDirectories(file.getParent());
        resolve(root, path);
        String id = null;
        if (Files.exists(file)) {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) throw new ValidationException("Unsafe file");
            id = Instant.now().toEpochMilli() + "-" + Ids.next() + ".bak";
            Files.copy(file, resolve(snapshots, id));
        }
        var tmp = Files.createTempFile(file.getParent(), ".a1ex-", ".tmp");
        try {
            Files.writeString(tmp, content);
            Files.move(tmp, resolve(root, path), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return new Change(path, id, content.substring(0, Math.min(500, content.length())));
    }

    public Change restore(Path root, String path, String snapshotId) throws IOException {
        if (!snapshotId.matches("[0-9]+-[A-Za-z0-9_-]+\\.bak")) throw new ValidationException("Invalid snapshot");
        return write(root, path, read(snapshots, snapshotId));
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
