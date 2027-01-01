package io.a1ex.tools;

import java.nio.file.Path;

/** Shared with identity and knowledge imports without introducing a module cycle. */
public final class WorkspacePathGuard {
    private WorkspacePathGuard() {}

    public static Path resolve(Path root, String relative) {
        return io.a1ex.common.util.WorkspacePathGuard.resolve(root, relative);
    }
}
