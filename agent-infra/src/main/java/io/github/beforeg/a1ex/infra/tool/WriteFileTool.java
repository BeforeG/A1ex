package io.github.beforeg.a1ex.infra.tool;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import io.github.beforeg.a1ex.core.tool.A1exTool;
import io.github.beforeg.a1ex.core.tool.ToolPreview;
import io.github.beforeg.a1ex.core.tool.ToolRisk;
import io.github.beforeg.a1ex.infra.workspace.WorkspaceFileService;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** 写入工作区文件：需要用户确认。 */
public final class WriteFileTool implements A1exTool {

    /** 工具名。 */
    public static final String NAME = "write_file";

    private final WorkspaceFileService files;

    public WriteFileTool(WorkspaceFileService files) {
        this.files = Objects.requireNonNull(files, "files");
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "把文本写入工作区里的文件（UTF-8，单次最大 2 MB）。" + "append=true 追加到末尾，否则覆盖整个文件；父目录必须已经存在。";
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.WRITE;
    }

    @Override
    public ToolSpecification specification() {
        return ToolSpecification.builder()
                .name(NAME)
                .description(description())
                .parameters(
                        JsonObjectSchema.builder()
                                .addStringProperty("path", "要写入的文件，绝对路径或相对工作区")
                                .addStringProperty("content", "要写入的完整文本内容")
                                .addBooleanProperty("append", "true 表示追加到末尾，默认覆盖")
                                .required("path", "content")
                                .build())
                .build();
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        return files.write(
                ToolArguments.requireString(arguments, "path"),
                ToolArguments.optionalText(arguments, "content"),
                ToolArguments.optionalBoolean(arguments, "append", false));
    }

    @Override
    public Optional<ToolPreview> preview(Map<String, Object> arguments) {
        return Optional.of(
                files.previewWrite(
                        ToolArguments.requireString(arguments, "path"),
                        ToolArguments.optionalText(arguments, "content"),
                        ToolArguments.optionalBoolean(arguments, "append", false)));
    }
}
