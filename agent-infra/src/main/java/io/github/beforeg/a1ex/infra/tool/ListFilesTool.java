package io.github.beforeg.a1ex.infra.tool;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.workspace.WorkspaceFileService;
import java.util.Map;
import java.util.Objects;

/** 列出工作区目录：只读，不需要确认。 */
public final class ListFilesTool implements A1exTool {

    /** 工具名。 */
    public static final String NAME = "list_files";

    private final WorkspaceFileService files;

    public ListFilesTool(WorkspaceFileService files) {
        this.files = Objects.requireNonNull(files, "files");
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "列出工作区里某个目录下的文件和子目录（带大小）。只能访问设置页添加的工作区；" + "不传 path 时列出所有工作区的根目录。";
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
                                .addStringProperty("path", "要列出的目录，绝对路径或相对工作区；省略则列出工作区根目录")
                                .build())
                .build();
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        return files.list(ToolArguments.optionalString(arguments, "path", null));
    }
}
