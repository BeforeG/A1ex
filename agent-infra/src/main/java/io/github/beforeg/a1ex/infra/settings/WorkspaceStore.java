package io.github.beforeg.a1ex.infra.settings;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 工作区列表的持久化。
 *
 * <p>工作区是用户授权给 Agent 读写文件的目录，可以有多个。列表以 JSON 数组存在 {@code setting} 表里，读的时候会过滤掉
 * 已经不存在或不是目录的条目（用户可能手动删了目录）。
 */
public final class WorkspaceStore {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> LIST_TYPE = new TypeReference<>() {};

    private final SettingsRepository settings;

    public WorkspaceStore(SettingsRepository settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /** 当前的合法工作区（已规范化绝对路径，去重，按加入顺序）。 */
    public List<Path> list() {
        return readAll().stream()
                .filter(path -> path.toFile().isDirectory())
                .map(path -> path.toAbsolutePath().normalize())
                .distinct()
                .toList();
    }

    /** 加入一个工作区（重复加入不报错）。 */
    public List<Path> add(Path workspace) {
        Path normalized =
                Objects.requireNonNull(workspace, "workspace").toAbsolutePath().normalize();
        List<Path> current = new ArrayList<>(readAll());
        if (current.stream()
                .noneMatch(existing -> existing.toAbsolutePath().normalize().equals(normalized))) {
            current.add(normalized);
            writeAll(current);
        }
        return list();
    }

    /** 移除一个工作区（不存在也不报错）。 */
    public List<Path> remove(Path workspace) {
        Path normalized =
                Objects.requireNonNull(workspace, "workspace").toAbsolutePath().normalize();
        List<Path> remaining =
                readAll().stream()
                        .filter(existing ->
                                !existing.toAbsolutePath().normalize().equals(normalized))
                        .toList();
        writeAll(remaining);
        return list();
    }

    private List<Path> readAll() {
        String json = settings.getOrDefault(SettingsKeys.WORKSPACES, "[]");
        try {
            List<String> values = MAPPER.readValue(json, LIST_TYPE);
            return values.stream().map(Path::of).toList();
        } catch (IOException | RuntimeException e) {
            // 数据坏了就当作没有工作区，不要让整个设置页打不开
            return List.of();
        }
    }

    private void writeAll(List<Path> workspaces) {
        List<String> values = workspaces.stream().map(Path::toString).toList();
        try {
            settings.put(SettingsKeys.WORKSPACES, MAPPER.writeValueAsString(values));
        } catch (IOException e) {
            throw new SettingsException("保存工作区列表失败（" + e.getMessage() + "）", e);
        }
    }
}
