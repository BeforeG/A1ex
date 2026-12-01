package io.github.beforeg.a1ex.core.tool;

import dev.langchain4j.agent.tool.ToolSpecification;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 已注册工具的集合，按名字索引。 */
public final class ToolRegistry {

    private final Map<String, A1exTool> tools = new LinkedHashMap<>();

    public ToolRegistry(Collection<? extends A1exTool> tools) {
        for (A1exTool tool : tools) {
            if (this.tools.put(tool.name(), tool) != null) {
                throw new IllegalArgumentException("工具名重复：" + tool.name());
            }
        }
    }

    /** 空注册表。 */
    public static ToolRegistry empty() {
        return new ToolRegistry(List.of());
    }

    public Optional<A1exTool> find(String name) {
        return Optional.ofNullable(tools.get(name));
    }

    public Collection<A1exTool> all() {
        return List.copyOf(tools.values());
    }

    /** 交给模型的工具定义。 */
    public List<ToolSpecification> specifications() {
        return tools.values().stream().map(A1exTool::specification).toList();
    }

    public boolean isEmpty() {
        return tools.isEmpty();
    }
}
