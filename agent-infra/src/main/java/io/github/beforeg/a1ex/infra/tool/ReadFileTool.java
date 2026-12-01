package io.github.beforeg.a1ex.infra.tool;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.workspace.WorkspaceFileService;
import java.util.Map;
import java.util.Objects;

/** 读取工作区里的文本文件：只读，不需要确认。 */
public final class ReadFileTool implements A1exTool {

    /** 工具名。 */
    public static final String NAME = "read_file";

    private final WorkspaceFileService files;

    public ReadFileTool(WorkspaceFileService files) {
        this.files = Objects.requireNonNull(files, "files");
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "读取工作区里的文本文件（UTF-8）。最大 1 MB、最多返回前 2000 行；" + "二进制文件会报错，超大文件请先用 search_files 定位。";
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
                                .addStringProperty("path", "要读取的文件，绝对路径或相对工作区")
                                .required("path")
                                .build())
                .build();
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        return files.read(ToolArguments.requireString(arguments, "path"));
    }
}
