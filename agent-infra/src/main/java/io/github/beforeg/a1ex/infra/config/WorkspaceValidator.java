package io.github.beforeg.a1ex.infra.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * 工作区的合法性检查。
 *
 * <p>计划要求：工作区（用户授权给 Agent 读写文件的目录）不得包含、也不得位于配置目录与数据目录——否则 Agent 可能改到自己的数据库、密钥文件或备份。
 */
public final class WorkspaceValidator {

    private final Path configDir;
    private final DataDirectory dataDirectory;

    public WorkspaceValidator(Path configDir, DataDirectory dataDirectory) {
        this.configDir =
                Objects.requireNonNull(configDir, "configDir").toAbsolutePath().normalize();
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
    }

    /**
     * 校验工作区。
     *
     * @param workspace 待加入的目录
     * @throws DataDirectoryException 不存在、不是目录、或与配置/数据目录有包含关系
     */
    public void validate(Path workspace) {
        Path candidate =
                Objects.requireNonNull(workspace, "workspace").toAbsolutePath().normalize();
        if (!Files.isDirectory(candidate)) {
            throw new DataDirectoryException("工作区必须是已经存在的目录：" + candidate);
        }
        // 数据目录默认在配置目录里面，所以先判数据目录，报错信息更准确
        if (PathRelations.isSameOrInside(candidate, dataDirectory.root())) {
            throw new DataDirectoryException("工作区不能是数据目录或它的一部分：" + candidate);
        }
        if (PathRelations.isSameOrInside(candidate, configDir)) {
            throw new DataDirectoryException("工作区不能是配置目录或它的一部分：" + candidate);
        }
        if (PathRelations.isSameOrInside(dataDirectory.root(), candidate)) {
            throw new DataDirectoryException("数据目录不能位于工作区内：" + candidate);
        }
        if (PathRelations.isSameOrInside(configDir, candidate)) {
            throw new DataDirectoryException("配置目录不能位于工作区内：" + candidate);
        }
    }
}
