package io.github.beforeg.a1ex.infra.config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * 路径关系判断：是否同一个目录、是否互为上下级。
 *
 * <p>Windows 上统一转小写再比较（同一路径可能因为大小写、目录联接、8.3 短名而写法不同）；只有两边都存在时才额外用 {@link Files#isSameFile} 兜住符号链接。
 */
public final class PathRelations {

    private static final boolean IS_WINDOWS = File.separatorChar == '\\';

    private PathRelations() {}

    /** 两个路径是否指向同一个位置。 */
    public static boolean isSame(Path left, Path right) {
        if (comparable(left).equals(comparable(right))) {
            return true;
        }
        try {
            return Files.exists(left) && Files.exists(right) && Files.isSameFile(left, right);
        } catch (IOException e) {
            return false;
        }
    }

    /** {@code child} 是 {@code parent} 本身或在它里面。 */
    public static boolean isSameOrInside(Path child, Path parent) {
        String childText = comparable(child);
        String parentText = comparable(parent);
        return childText.equals(parentText) || childText.startsWith(parentText + "/");
    }

    /** 规范化成「正斜杠」字符串，Windows 下转小写。 */
    public static String comparable(Path path) {
        String text = path.toAbsolutePath().normalize().toString().replace('\\', '/');
        return IS_WINDOWS ? text.toLowerCase(Locale.ROOT) : text;
    }
}
