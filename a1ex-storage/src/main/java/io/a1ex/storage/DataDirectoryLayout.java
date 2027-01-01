package io.a1ex.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public record DataDirectoryLayout(Path root) {
    public DataDirectoryLayout {
        root = root.toAbsolutePath().normalize();
        try {
            root = Files.createDirectories(root).toRealPath();
            for (String name : new String[]{"identity", "snapshots", "exports"}) {
                Path child = root.resolve(name);
                Files.createDirectories(child);
                if (!child.toRealPath().equals(child)) throw new IOException("Redirected data directory");
            }
            for (String name : new String[]{"a1ex.db", "vault.enc", ".vault.key"}) {
                if (Files.isSymbolicLink(root.resolve(name))) throw new IOException("Symbolic link in data directory");
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot initialize data directory", e);
        }
    }

    public Path database() { return root.resolve("a1ex.db"); }
    public Path vault() { return root.resolve("vault.enc"); }
    public Path key() { return root.resolve(".vault.key"); }
    public Path identity() { return root.resolve("identity"); }
    public Path snapshots() { return root.resolve("snapshots"); }
    public Path exports() { return root.resolve("exports"); }
}
