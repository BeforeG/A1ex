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

/** 删除工作区文件：移到回收目录，需要用户确认。 */
public final class DeleteFileTool implements A1exTool {

    /** 工具名。 */
    public static final String NAME = "delete_file";

    private final WorkspaceFileService files;

    public DeleteFileTool(WorkspaceFileService files) {
        this.files = Objects.requireNonNull(files, "files");
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "把工作区里的一个文件移到回收目录（不是彻底删除，用户可以从那里恢复）。只能删普通文件，不能删目录。";
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.DELETE;
    }

    @Override
    public ToolSpecification specification() {
        return ToolSpecification.builder()
                .name(NAME)
                .description(description())
                .parameters(
                        JsonObjectSchema.builder()
                                .addStringProperty("path", "要删除的文件，绝对路径或相对工作区")
                                .required("path")
                                .build())
                .build();
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        return files.delete(ToolArguments.requireString(arguments, "path"));
    }

    @Override
    public Optional<ToolPreview> preview(Map<String, Object> arguments) {
        return Optional.of(files.previewDelete(ToolArguments.requireString(arguments, "path")));
    }
}
