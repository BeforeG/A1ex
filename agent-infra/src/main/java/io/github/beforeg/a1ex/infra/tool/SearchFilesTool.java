package io.github.beforeg.a1ex.infra.tool;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.workspace.WorkspaceFileService;
import java.util.Map;
import java.util.Objects;

/** 在工作区里按关键字搜索文本：只读，不需要确认。 */
public final class SearchFilesTool implements A1exTool {

    /** 工具名。 */
    public static final String NAME = "search_files";

    private final WorkspaceFileService files;

    public SearchFilesTool(WorkspaceFileService files) {
        this.files = Objects.requireNonNull(files, "files");
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "在工作区里按关键字搜索文本内容（不区分大小写），返回「文件:行号: 内容」。"
                + "最多 50 条；跳过 .git、node_modules、target 等目录和二进制文件。";
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.READ;
    }

    @Override
    public ToolSpecification specification() {
        return ToolSpecification.builder()
                .name(NAME)
                .description(description())
                .parameters(
                        JsonObjectSchema.builder()
                                .addStringProperty("query", "要搜索的文字")
                                .required("query")
                                .addStringProperty("path", "搜索范围（目录或文件），省略则搜索所有工作区")
                                .build())
                .build();
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        return files.search(
                ToolArguments.optionalString(arguments, "path", null),
                ToolArguments.requireString(arguments, "query"));
    }
}
