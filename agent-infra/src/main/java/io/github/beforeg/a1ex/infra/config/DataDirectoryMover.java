package io.github.beforeg.a1ex.infra.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * 更换数据目录：先复制、再逐文件校验、最后才改 {@code bootstrap.json}。
 *
 * <p>旧目录里的数据不会被删除，用户确认新目录可用后再自行清理。
 */
public final class DataDirectoryMover {

    private final BootstrapConfigStore bootstrap;

    public DataDirectoryMover(BootstrapConfigStore bootstrap) {
        this.bootstrap = Objects.requireNonNull(bootstrap, "bootstrap");
    }

    /**
     * 把数据从当前目录复制到新目录并切换过去。
     *
     * @param current 当前数据目录
     * @param target 新的数据目录（会被创建）
     * @return 复制结果
     * @throws IllegalArgumentException 两个目录相同，或互为上下级
     * @throws DataDirectoryException 目标不可写、已有数据库、复制或校验失败
     */
    public DataDirectoryMoveResult switchTo(DataDirectory current, DataDirectory target) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(target, "target");
        Path from = real(current.root());
        Path to = real(target.root());

        if (from.equals(to)) {
            throw new IllegalArgumentException("新数据目录与当前目录相同：" + current.root());
        }
        if (to.startsWith(from) || from.startsWith(to)) {
            throw new IllegalArgumentException(
                    "新数据目录不能是当前目录的上级或下级：" + current.root() + " -> " + target.root());
        }
        if (Files.exists(target.databaseFile())) {
            throw new DataDirectoryException(
                    "目标目录里已经有 agent.db：" + target.databaseFile() + "。请换一个空目录，避免覆盖已有数据。");
        }

        target.ensureUsable();

        List<Path> relativeFiles = listFiles(current.root());
        long bytesCopied = 0;
        for (Path relative : relativeFiles) {
            Path source = current.root().resolve(relative);
            Path destination = target.root().resolve(relative);
            try {
                Files.createDirectories(destination.getParent());
                Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
                bytesCopied += Files.size(destination);
            } catch (IOException e) {
                throw new DataDirectoryException(
                        "复制文件失败：" + source + " -> " + destination + "（" + e.getMessage() + "）", e);
            }
        }

        verifyCopies(current.root(), target.root(), relativeFiles);

        bootstrap.writeDataDir(target.root());

        return new DataDirectoryMoveResult(target, relativeFiles.size(), bytesCopied);
    }

    /** 列出目录下所有普通文件的相对路径，按路径排序保证结果稳定。 */
    private static List<Path> listFiles(Path root) {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> result = new ArrayList<>();
            walk.filter(Files::isRegularFile)
                    .map(path -> root.relativize(path))
                    .sorted()
                    .forEach(result::add);
            return result;
        } catch (IOException e) {
            throw new DataDirectoryException("读取数据目录失败：" + root + "（" + e.getMessage() + "）", e);
        }
    }

    /** 逐个文件比对大小与 SHA-256，任何不一致都判定为复制失败。 */
    private static void verifyCopies(Path sourceRoot, Path targetRoot, List<Path> relativeFiles) {
        for (Path relative : relativeFiles) {
            Path source = sourceRoot.resolve(relative);
            Path copy = targetRoot.resolve(relative);
            try {
                if (!Files.isRegularFile(copy)) {
                    throw new DataDirectoryException("复制后缺少文件：" + copy);
                }
                if (Files.size(source) != Files.size(copy)) {
                    throw new DataDirectoryException("复制后大小不一致：" + copy);
                }
                if (!sha256(source).equals(sha256(copy))) {
                    throw new DataDirectoryException("复制后内容校验失败：" + copy);
                }
            } catch (IOException e) {
                throw new DataDirectoryException(
                        "校验复制结果失败：" + copy + "（" + e.getMessage() + "）", e);
            }
        }
        List<Path> targetFiles = listFiles(targetRoot);
        for (Path extra : targetFiles) {
            if (!relativeFiles.contains(extra)) {
                throw new DataDirectoryException("目标目录里出现了多余的文件：" + targetRoot.resolve(extra));
            }
        }
    }

    private static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前 JDK 不支持 SHA-256", e);
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** 目录存在时取真实路径（解开符号链接与目录联接），不存在时用规范化绝对路径。 */
    private static Path real(Path path) {
        try {
            return Files.exists(path) ? path.toRealPath() : path.toAbsolutePath().normalize();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    /**
     * 更换数据目录的结果。
     *
     * @param target 切换后的数据目录
     * @param filesCopied 复制的文件数
     * @param bytesCopied 复制的字节数
     */
    public record DataDirectoryMoveResult(
            DataDirectory target, int filesCopied, long bytesCopied) {}
}
