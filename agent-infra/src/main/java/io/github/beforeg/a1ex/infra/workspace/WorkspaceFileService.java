package io.github.beforeg.a1ex.infra.workspace;

import io.github.beforeg.a1ex.core.tool.ToolException;
import io.github.beforeg.a1ex.core.tool.ToolPreview;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 文件工具的真正实现：每次操作前都先用 {@link WorkspacePathGuard} 校验路径。
 *
 * <p>限制（都可预期地报错，而不是把超大输出塞给模型）：
 *
 * <ul>
 *   <li>读文本：超过 1 MB 拒绝；只返回前 2000 行；含 NUL 或不是 UTF-8 的二进制拒绝。
 *   <li>写文本：超过 2 MB 拒绝；目标是目录拒绝；父目录必须存在。
 *   <li>删除：只删普通文件，移到数据目录下的 {@code trash/}，不真正抹掉。
 *   <li>搜索：最多 50 条命中；跳过 {@code .git}、{@code node_modules} 等目录。
 * </ul>
 */
public final class WorkspaceFileService {

    /** 单个文件读入内存的上限。 */
    public static final long MAX_READ_BYTES = 1024L * 1024;

    /** 单次读取返回的最大行数。 */
    public static final int MAX_READ_LINES = 2000;

    /** 单次写入内容的上限。 */
    public static final long MAX_WRITE_BYTES = 2L * 1024 * 1024;

    /** 目录列表最多显示的条目数。 */
    public static final int MAX_LIST_ENTRIES = 200;

    /** 搜索最多返回的命中数。 */
    public static final int MAX_SEARCH_HITS = 50;

    /** 搜索时跳过的目录名（大小写不敏感）。 */
    private static final Set<String> SKIP_DIRECTORIES =
            Set.of(
                    ".git",
                    ".svn",
                    ".hg",
                    ".idea",
                    ".vscode",
                    ".gradle",
                    ".mvn",
                    "node_modules",
                    "target",
                    "build",
                    "dist",
                    "out",
                    ".cache");

    private static final int BINARY_HEAD_BYTES = 8192;
    private static final int MAX_HIT_LINE_LENGTH = 300;

    private final WorkspacePathGuard guard;
    private final DataDirectory dataDirectory;

    public WorkspaceFileService(WorkspacePathGuard guard, DataDirectory dataDirectory) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
    }

    /** 列出工作区目录：不传路径时列出所有工作区根目录。 */
    public String list(String rawPath) {
        List<Path> roots = guard.roots();
        if (roots.isEmpty()) {
            throw new ToolException("还没有设置工作区。请先在设置页添加一个允许访问的目录。");
        }
        String path = rawPath == null ? "" : rawPath.trim();
        if (path.isEmpty() || path.equals(".")) {
            if (roots.size() == 1) {
                return listDirectory(roots.get(0));
            }
            StringBuilder builder = new StringBuilder();
            for (Path root : roots) {
                builder.append("== ").append(root).append(" ==\n");
                builder.append(listDirectory(root)).append("\n\n");
            }
            return builder.toString().stripTrailing();
        }
        return listDirectory(guard.resolveDirectory(path));
    }

    private String listDirectory(Path directory) {
        List<Path> entries;
        try (Stream<Path> stream = Files.list(directory)) {
            entries =
                    stream.sorted(
                                    Comparator.comparing((Path entry) -> !Files.isDirectory(entry))
                                            .thenComparing(entry ->
                                                    entry.getFileName()
                                                            .toString()
                                                            .toLowerCase(Locale.ROOT)))
                            .toList();
        } catch (IOException e) {
            throw new ToolException("读取目录失败：" + directory + "（" + e.getMessage() + "）", e);
        }
        StringBuilder builder = new StringBuilder();
        builder.append("目录：").append(directory).append('\n');
        if (entries.isEmpty()) {
            builder.append("（空目录）");
            return builder.toString();
        }
        builder.append("共 ").append(entries.size()).append(" 项");
        if (entries.size() > MAX_LIST_ENTRIES) {
            builder.append("（只显示前 ").append(MAX_LIST_ENTRIES).append(" 项）");
        }
        builder.append("：\n");
        for (int i = 0; i < Math.min(entries.size(), MAX_LIST_ENTRIES); i++) {
            Path entry = entries.get(i);
            if (Files.isDirectory(entry)) {
                builder.append("[目录] ").append(entry).append('\n');
            } else {
                builder.append("[文件] ").append(entry).append("（").append(sizeOf(entry));
                builder.append("）\n");
            }
        }
        return builder.toString().stripTrailing();
    }

    /** 读取文本文件，带行号头信息；超长、二进制会报错。 */
    public String read(String rawPath) {
        Path file = guard.resolveExisting(rawPath);
        if (!Files.isRegularFile(file)) {
            throw new ToolException("不是普通文件（可能是目录或设备）：" + rawPath);
        }
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            throw new ToolException("无法读取文件大小：" + file + "（" + e.getMessage() + "）", e);
        }
        if (size > MAX_READ_BYTES) {
            throw new ToolException(
                    "文件太大（"
                            + formatSize(size)
                            + "），文本读取上限是 "
                            + formatSize(MAX_READ_BYTES)
                            + "。可以先用 search_files 找到相关位置，或拆成小文件。");
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new ToolException("读取文件失败：" + file + "（" + e.getMessage() + "）", e);
        }
        String text = decodeText(bytes, file);
        List<String> lines = text.lines().toList();
        boolean truncated = lines.size() > MAX_READ_LINES;
        StringBuilder builder = new StringBuilder();
        builder.append("文件：").append(file).append('\n');
        builder.append("大小：").append(formatSize(size)).append("，共 ").append(lines.size());
        builder.append(" 行\n");
        if (truncated) {
            builder.append("（内容过长，只显示前 ").append(MAX_READ_LINES).append(" 行）\n");
        }
        builder.append("----\n");
        int shown = Math.min(lines.size(), MAX_READ_LINES);
        for (int i = 0; i < shown; i++) {
            builder.append(lines.get(i)).append('\n');
        }
        if (truncated) {
            builder.append("…（后面还有 ").append(lines.size() - shown).append(" 行未显示）\n");
        }
        return builder.toString().stripTrailing();
    }

    /** 在工作区里搜索文本，返回「文件:行号: 内容」。 */
    public String search(String rawPath, String query) {
        if (query == null || query.isBlank()) {
            throw new ToolException("搜索内容不能为空");
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        List<Path> starts;
        String path = rawPath == null ? "" : rawPath.trim();
        if (path.isEmpty() || path.equals(".")) {
            starts = guard.roots();
            if (starts.isEmpty()) {
                throw new ToolException("还没有设置工作区。请先在设置页添加一个允许访问的目录。");
            }
        } else {
            Path target = guard.resolveExisting(path);
            starts = List.of(target);
        }
        List<String> hits = new ArrayList<>();
        int[] scanned = {0};
        boolean limitReached = false;
        for (Path start : starts) {
            limitReached |= walkAndSearch(start, needle, hits, scanned);
            if (limitReached) {
                break;
            }
        }
        StringBuilder builder = new StringBuilder();
        if (hits.isEmpty()) {
            builder.append("没有找到包含「").append(query.trim()).append("」的内容");
            builder.append("（搜索了 ").append(scanned[0]).append(" 个文件）。");
            return builder.toString();
        }
        builder.append("找到 ").append(hits.size()).append(" 处匹配");
        if (limitReached) {
            builder.append("（已达到 ").append(MAX_SEARCH_HITS).append(" 处上限，可能还有更多）");
        }
        builder.append("：\n");
        for (String hit : hits) {
            builder.append(hit).append('\n');
        }
        return builder.toString().stripTrailing();
    }

    /**
     * @return 是否因为达到上限而提前结束
     */
    private boolean walkAndSearch(Path start, String needle, List<String> hits, int[] scanned) {
        boolean[] limitReached = {false};
        try {
            Files.walkFileTree(
                    start,
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult preVisitDirectory(
                                Path directory, BasicFileAttributes attributes) {
                            if (!directory.equals(start)
                                    && SKIP_DIRECTORIES.contains(
                                            directory
                                                    .getFileName()
                                                    .toString()
                                                    .toLowerCase(Locale.ROOT))) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFile(
                                Path file, BasicFileAttributes attributes) {
                            if (hits.size() >= MAX_SEARCH_HITS) {
                                limitReached[0] = true;
                                return FileVisitResult.TERMINATE;
                            }
                            if (!attributes.isRegularFile() || attributes.size() > MAX_READ_BYTES) {
                                return FileVisitResult.CONTINUE;
                            }
                            scanned[0]++;
                            List<String> lines = readTextLines(file);
                            if (lines == null) {
                                return FileVisitResult.CONTINUE;
                            }
                            for (int lineNumber = 0; lineNumber < lines.size(); lineNumber++) {
                                String line = lines.get(lineNumber);
                                if (line.toLowerCase(Locale.ROOT).contains(needle)) {
                                    hits.add(
                                            file
                                                    + ":"
                                                    + (lineNumber + 1)
                                                    + ": "
                                                    + shorten(line.strip()));
                                    if (hits.size() >= MAX_SEARCH_HITS) {
                                        limitReached[0] = true;
                                        return FileVisitResult.TERMINATE;
                                    }
                                }
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException error) {
                            // 没权限的文件跳过即可，搜索不应该因为一个文件失败
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            throw new ToolException("搜索失败（" + e.getMessage() + "）：" + start, e);
        }
        return limitReached[0];
    }

    /** 把文件读成文本行；二进制或读不了时返回 {@code null}（搜索里跳过）。 */
    private static List<String> readTextLines(Path file) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            String text = decodeText(bytes, file);
            return text.lines().toList();
        } catch (IOException | ToolException e) {
            return null;
        }
    }

    /** 写入文本：{@code append=false} 覆盖，{@code append=true} 追加。 */
    public String write(String rawPath, String content, boolean append) {
        String text = content == null ? "" : content;
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_WRITE_BYTES) {
            throw new ToolException(
                    "内容太大（"
                            + formatSize(bytes.length)
                            + "），单次写入上限是 "
                            + formatSize(MAX_WRITE_BYTES)
                            + "。可以拆成多次写入。");
        }
        Path file = guard.resolveForWrite(rawPath);
        boolean existed = Files.exists(file);
        try {
            if (append) {
                Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } else {
                Files.write(
                        file,
                        bytes,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING);
            }
        } catch (IOException e) {
            throw new ToolException("写入失败：" + file + "（" + e.getMessage() + "）", e);
        }
        String action = !existed ? "已新建" : (append ? "已追加" : "已覆盖");
        return action + "文件：" + file + "（" + bytes.length + " 字节，UTF-8）";
    }

    /** 写入前预览：目标路径、大小变化与逐行差异，给确认弹窗用。 */
    public ToolPreview previewWrite(String rawPath, String content, boolean append) {
        String text = content == null ? "" : content;
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_WRITE_BYTES) {
            throw new ToolException(
                    "内容太大（"
                            + formatSize(bytes.length)
                            + "），单次写入上限是 "
                            + formatSize(MAX_WRITE_BYTES)
                            + "。");
        }
        Path file = guard.resolveForWrite(rawPath);
        boolean existed = Files.exists(file);
        long previousBytes = existed ? sizeOfBytes(file) : 0;
        List<String> beforeLines = existed ? readTextLines(file) : List.of();
        List<String> newLines = text.lines().toList();
        String diff;
        if (append || !existed) {
            diff = LineDiff.added(newLines);
        } else if (beforeLines == null) {
            diff = "原文件不是 UTF-8 文本，覆盖后原内容不可恢复";
        } else {
            diff = LineDiff.unified(beforeLines, newLines);
        }
        String name = file.getFileName().toString();
        String summary;
        if (!existed) {
            summary = "新建文件 " + name + "（" + formatSize(bytes.length) + "）";
        } else if (append) {
            summary =
                    "追加到文件 "
                            + name
                            + "（当前 "
                            + formatSize(previousBytes)
                            + "，追加 "
                            + newLines.size()
                            + " 行）";
        } else {
            summary =
                    "覆盖文件 "
                            + name
                            + "（"
                            + formatSize(previousBytes)
                            + " → "
                            + formatSize(bytes.length)
                            + "）";
        }
        return new ToolPreview(summary, file.toString(), diff);
    }

    /** 删除前预览：目标路径、大小，并说明会移到回收目录。 */
    public ToolPreview previewDelete(String rawPath) {
        Path file = guard.resolveExisting(rawPath);
        if (!Files.isRegularFile(file)) {
            throw new ToolException("只能删除普通文件，目录请自己处理：" + rawPath);
        }
        return new ToolPreview(
                "删除文件 " + file.getFileName() + "（" + sizeOf(file) + "）：移到回收目录，可以恢复",
                file.toString(),
                null);
    }

    /** 把文件移到数据目录下的回收目录（不真正删除，用户可恢复）。 */
    public String delete(String rawPath) {
        Path file = guard.resolveExisting(rawPath);
        if (!Files.isRegularFile(file)) {
            throw new ToolException("只能删除普通文件，目录请自己处理：" + rawPath);
        }
        Path trash = dataDirectory.trashDir();
        try {
            Files.createDirectories(trash);
            Path target = uniqueTrashPath(trash, file.getFileName().toString());
            Files.move(file, target);
            return "已把文件移到回收目录（可以恢复）：" + file + " → " + target;
        } catch (IOException e) {
            throw new ToolException("删除失败：" + file + "（" + e.getMessage() + "）", e);
        }
    }

    private static Path uniqueTrashPath(Path trash, String fileName) {
        String stamp =
                DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").format(LocalDateTime.now());
        Path target = trash.resolve(stamp + "-" + fileName);
        int suffix = 1;
        while (Files.exists(target)) {
            target = trash.resolve(stamp + "-" + suffix + "-" + fileName);
            suffix++;
        }
        return target;
    }

    /** UTF-8 解码并识别二进制；不是文本就抛可读错误。 */
    private static String decodeText(byte[] bytes, Path file) {
        int headLength = Math.min(bytes.length, BINARY_HEAD_BYTES);
        for (int i = 0; i < headLength; i++) {
            if (bytes[i] == 0) {
                throw new ToolException("这是二进制文件（含 NUL 字节），不能当文本读取：" + file);
            }
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        int replacement = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\uFFFD') {
                replacement++;
            }
        }
        if (!text.isEmpty() && replacement * 100L > text.length()) {
            throw new ToolException("这不像 UTF-8 文本（可能是二进制或其它编码）：" + file);
        }
        return text;
    }

    private static String sizeOf(Path file) {
        try {
            return formatSize(Files.size(file));
        } catch (IOException e) {
            return "大小未知";
        }
    }

    private static long sizeOfBytes(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return -1;
        }
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String shorten(String line) {
        return line.length() <= MAX_HIT_LINE_LENGTH
                ? line
                : line.substring(0, MAX_HIT_LINE_LENGTH) + "…";
    }
}
