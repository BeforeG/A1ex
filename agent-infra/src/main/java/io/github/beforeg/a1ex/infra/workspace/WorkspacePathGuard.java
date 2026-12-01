package io.github.beforeg.a1ex.infra.workspace;

import io.github.beforeg.a1ex.core.tool.ToolException;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.config.PathRelations;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 文件工具的路径防护。
 *
 * <p>所有交给 Agent 的路径都要先经过这里：解析真实路径（跟随符号链接、目录联接），再判断是否落在用户添加的工作区内。
 * 相对路径按「第一个工作区」解析；绝对路径必须本身就在某个工作区里。越界（{@code ../}、绝对路径、符号链接跳出）、 网络共享（UNC）、Windows
 * 保留设备名（CON、NUL…）、备用数据流（{@code file.txt:stream}）都会被拒绝。
 *
 * <p>另外还拒绝落在配置目录与数据目录里的路径——正常流程下工作区校验已经保证两者不相交，这里是第二道防线， 防止将来有人绕过设置页直接把目录写成工作区。
 */
public final class WorkspacePathGuard {

    private static final boolean WINDOWS = File.separatorChar == '\\';

    /** Windows 保留设备名（不区分大小写，带不带扩展名都算）。 */
    private static final Set<String> RESERVED_NAMES =
            Set.of(
                    "con", "prn", "aux", "nul", "conin$", "conout$", "com1", "com2", "com3", "com4",
                    "com5", "com6", "com7", "com8", "com9", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5",
                    "lpt6", "lpt7", "lpt8", "lpt9");

    private final Supplier<List<Path>> workspaceSupplier;
    private final Path configDir;
    private final DataDirectory dataDirectory;

    /**
     * @param workspaces 每次调用时取当前工作区列表（用户可能随时在设置页增删）
     * @param configDir 配置目录，禁止访问
     * @param dataDirectory 数据目录，禁止访问
     */
    public WorkspacePathGuard(
            Supplier<List<Path>> workspaces, Path configDir, DataDirectory dataDirectory) {
        this.workspaceSupplier = Objects.requireNonNull(workspaces, "workspaces");
        this.configDir =
                Objects.requireNonNull(configDir, "configDir").toAbsolutePath().normalize();
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
    }

    /** 当前合法工作区的真实路径（已跟随符号链接、去重、按加入顺序）。 */
    public List<Path> roots() {
        List<Path> roots = new ArrayList<>();
        for (Path workspace : workspaceSupplier.get()) {
            if (workspace == null) {
                continue;
            }
            try {
                Path real = workspace.toRealPath();
                if (!Files.isDirectory(real)) {
                    continue;
                }
                boolean duplicate =
                        roots.stream().anyMatch(existing -> PathRelations.isSame(existing, real));
                if (!duplicate) {
                    roots.add(real);
                }
            } catch (IOException e) {
                // 目录被删掉了：跳过，不让一个失效的工作区拖垮所有工具
            }
        }
        return roots;
    }

    /**
     * 解析路径并校验它落在工作区内。文件可以还不存在（用于写入）。
     *
     * @param rawPath 模型给的路径，相对路径按第一个工作区解析
     * @return 真实绝对路径（父目录与自身已解析符号链接）
     * @throws ToolException 路径非法、没有工作区、越界或指向配置/数据目录
     */
    public Path resolve(String rawPath) {
        Path requested = parse(rawPath);
        List<Path> roots = roots();
        if (roots.isEmpty()) {
            throw new ToolException("还没有设置工作区。请先在设置页添加一个允许访问的目录。");
        }
        Path candidate = chooseCandidate(requested, roots);
        Path real = realPath(candidate);
        if (roots.stream().noneMatch(root -> PathRelations.isSameOrInside(real, root))) {
            throw new ToolException("路径越界：只允许访问工作区里的文件，这个路径不在任何工作区内：" + candidate);
        }
        ensureNotPrivate(real);
        return real;
    }

    /** 解析一个必须存在的路径。 */
    public Path resolveExisting(String rawPath) {
        Path real = resolve(rawPath);
        if (!Files.exists(real)) {
            throw new ToolException("文件或目录不存在：" + rawPath);
        }
        return real;
    }

    /** 解析一个必须存在的目录。 */
    public Path resolveDirectory(String rawPath) {
        Path real = resolveExisting(rawPath);
        if (!Files.isDirectory(real)) {
            throw new ToolException("不是目录：" + rawPath);
        }
        return real;
    }

    /**
     * 解析写入目标：目标可以还不存在，但父目录必须存在且在工区内。
     *
     * @throws ToolException 父目录不存在、目标是目录等
     */
    public Path resolveForWrite(String rawPath) {
        Path real = resolve(rawPath);
        Path parent = real.getParent();
        if (parent == null || !Files.isDirectory(parent)) {
            throw new ToolException("父目录不存在，不能写入：" + real);
        }
        if (Files.isDirectory(real)) {
            throw new ToolException("目标是目录，不能当文件写入：" + rawPath);
        }
        return real;
    }

    private static Path chooseCandidate(Path requested, List<Path> roots) {
        if (requested.isAbsolute()) {
            return requested.normalize();
        }
        // 相对路径：先在所有工作区里找存在的目标，找不到就用第一个工作区（写新文件的情形）
        for (Path root : roots) {
            Path joined = root.resolve(requested).normalize();
            if (Files.exists(joined)) {
                return joined;
            }
        }
        return roots.get(0).resolve(requested).normalize();
    }

    private static Path parse(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new ToolException("路径不能为空");
        }
        String text = rawPath.trim();
        if (text.indexOf('\0') >= 0 || text.chars().anyMatch(c -> c < 0x20)) {
            throw new ToolException("路径里有控制字符，已拒绝：" + printable(text));
        }
        if (WINDOWS) {
            if (text.startsWith("\\\\")) {
                throw new ToolException("不支持网络共享（UNC）路径：" + text);
            }
            if (text.startsWith("\\") || text.startsWith("/")) {
                throw new ToolException("请用相对路径或带盘符的绝对路径：" + text);
            }
            if (hasIllegalColon(text)) {
                throw new ToolException("路径里不能有冒号（备用数据流或非法字符）：" + text);
            }
        }
        Path path;
        try {
            path = Path.of(text);
        } catch (InvalidPathException e) {
            throw new ToolException("路径格式不正确：" + text, e);
        }
        if (WINDOWS) {
            checkWindowsNames(path);
        }
        return path;
    }

    /**
     * 是否含非法冒号。盘符 {@code C:} 的冒号允许，其余（例如 {@code a.txt:stream}）都是备用数据流，拒绝。
     *
     * <p>Windows 的 {@code Path.of} 会直接对含冒号的路径抛异常，错误信息太笼统，所以提前检查。
     */
    private static boolean hasIllegalColon(String text) {
        int index = text.indexOf(':');
        while (index >= 0) {
            boolean driveLetter =
                    index == 1
                            && Character.isLetter(text.charAt(0))
                            && (text.length() == 2
                                    || text.charAt(2) == '\\'
                                    || text.charAt(2) == '/');
            if (!driveLetter) {
                return true;
            }
            index = text.indexOf(':', index + 1);
        }
        return false;
    }

    /**
     * 按 Windows 规则检查每一段名字。
     *
     * <p>Windows 会悄悄去掉结尾的点和空格、把 {@code con} 当设备而不是文件、把冒号后面的部分当备用数据流， 这些都会让「看起来在工作区里」的路径跑到别处，所以提前拒绝。
     */
    private static void checkWindowsNames(Path path) {
        for (Path segment : path) {
            String name = segment.toString();
            if (name.isEmpty() || name.equals(".") || name.equals("..")) {
                continue;
            }
            if (name.indexOf(':') >= 0) {
                throw new ToolException("路径里不能有冒号（备用数据流或非法字符）：" + name);
            }
            if (name.endsWith(".") || name.endsWith(" ")) {
                throw new ToolException("文件名不能以点或空格结尾（Windows 会去掉它们）：" + name);
            }
            String trimmed = name.strip();
            int dot = trimmed.indexOf('.');
            String base = dot < 0 ? trimmed : trimmed.substring(0, dot);
            if (RESERVED_NAMES.contains(base.strip().toLowerCase(Locale.ROOT))) {
                throw new ToolException("这是 Windows 保留设备名，不能当文件：" + name);
            }
            if (name.length() > 255) {
                throw new ToolException("文件名太长（超过 255 个字符）：" + name.substring(0, 32) + "…");
            }
        }
    }

    /** 把路径解析成真实路径：已存在的部分跟随符号链接，不存在的尾部原样拼回去。 */
    private static Path realPath(Path candidate) {
        Path absolute = candidate.toAbsolutePath().normalize();
        Path existing = absolute;
        Deque<Path> missing = new ArrayDeque<>();
        while (existing != null && !Files.exists(existing)) {
            Path name = existing.getFileName();
            if (name == null) {
                break;
            }
            missing.push(name);
            existing = existing.getParent();
        }
        if (existing == null) {
            throw new ToolException("无法解析路径：" + candidate);
        }
        try {
            Path real = existing.toRealPath();
            for (Path name : missing) {
                real = real.resolve(name);
            }
            return real;
        } catch (IOException e) {
            throw new ToolException("无法解析路径（" + e.getMessage() + "）：" + candidate, e);
        }
    }

    private void ensureNotPrivate(Path real) {
        Path realData = realPath(dataDirectory.root());
        if (PathRelations.isSameOrInside(real, realData)) {
            throw new ToolException("不能访问数据目录（数据库、密钥、日志都放在那里）：" + real);
        }
        Path realConfig = realPath(configDir);
        if (PathRelations.isSameOrInside(real, realConfig)) {
            throw new ToolException("不能访问配置目录（包含密钥文件）：" + real);
        }
    }

    private static String printable(String text) {
        return text.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}
