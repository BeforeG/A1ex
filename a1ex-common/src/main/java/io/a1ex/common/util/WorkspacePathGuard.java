package io.a1ex.common.util;

import io.a1ex.common.error.*;
import java.io.IOException;
import java.nio.file.*;

public final class WorkspacePathGuard {
    private WorkspacePathGuard() {}

    public static Path resolve(Path root, String relative) {
        try {
            Path base = root.toAbsolutePath().normalize();
            if (!Files.isDirectory(base) || !base.toRealPath().equals(base)) throw denied();
            if (relative == null || relative.startsWith("/") || relative.startsWith("\\")
                    || relative.contains(":") || relative.indexOf('\0') >= 0) throw denied();
            Path target = base;
            for (String part : relative.split("[/\\\\]+")) {
                if (part.isEmpty() || part.equals(".")) continue;
                if (part.equals("..") || part.endsWith(".") || part.endsWith(" ")
                        || part.equalsIgnoreCase(".vault.key") || part.equalsIgnoreCase("vault.enc")) throw denied();
                target = target.resolve(part);
                if (!target.startsWith(base) || Files.isSymbolicLink(target)) throw denied();
                if (!Files.notExists(target, LinkOption.NOFOLLOW_LINKS) && !target.toRealPath().equals(target)) {
                    throw denied();
                }
            }
            return target;
        } catch (InvalidPathException | IOException e) {
            throw denied();
        }
    }

    private static SecurityViolationException denied() {
        return new SecurityViolationException("Unsafe workspace path");
    }
}
