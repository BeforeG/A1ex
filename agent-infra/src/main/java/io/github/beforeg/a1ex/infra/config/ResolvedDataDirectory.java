package io.github.beforeg.a1ex.infra.config;

import java.nio.file.Path;
import java.util.Objects;

/**
 * 解析结果：最终用的数据目录，以及它是从哪儿来的。
 *
 * @param path 绝对、规范化后的数据目录
 * @param source 目录来源
 */
public record ResolvedDataDirectory(Path path, DataDirectorySource source) {

    public ResolvedDataDirectory {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(source, "source");
        path = path.toAbsolutePath().normalize();
    }
}
