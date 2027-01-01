package io.a1ex.tools;

import io.a1ex.common.model.Workspace;
import io.a1ex.common.error.ValidationException;
import java.nio.file.Path;

public record ToolContext(String conversationId, String runId, Workspace workspace) {
    public Path root() {
        if (workspace == null) throw new ValidationException("Select a workspace first");
        return WorkspacePathGuard.resolve(Path.of(workspace.rootPath()), "");
    }
}
