package io.a1ex.storage;

import io.a1ex.common.error.A1exException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

class SecretVaultTest {
    @TempDir Path root;

    @Test
    void encryptsWithFreshIvAndPersistsDeletions() throws Exception {
        var paths = new DataDirectoryLayout(root);
        var vault = new SecretVault(paths);
        vault.put("smtp", "confidential-password");
        byte[] first = Files.readAllBytes(paths.vault());
        assertThat(new String(first, StandardCharsets.ISO_8859_1)).doesNotContain("smtp", "confidential-password");
        vault.put("smtp", "confidential-password");
        assertThat(Files.readAllBytes(paths.vault())).isNotEqualTo(first);
        assertThat(new SecretVault(paths).get("smtp")).contains("confidential-password");
        vault.remove("smtp");
        assertThat(new SecretVault(paths).get("smtp")).isEmpty();
        assertThat(Files.size(paths.key())).isEqualTo(32);
        if (Files.getFileAttributeView(root, PosixFileAttributeView.class) != null) {
            assertThat(Files.getPosixFilePermissions(paths.key())).isEqualTo(PosixFilePermissions.fromString("rw-------"));
        } else if (Files.getFileAttributeView(root, AclFileAttributeView.class) != null) {
            assertThat(Files.getFileAttributeView(paths.key(), AclFileAttributeView.class).getAcl()).hasSize(1);
        }
    }

    @Test
    void tamperOrTruncationDoesNotResetTheVault() throws Exception {
        var paths = new DataDirectoryLayout(root);
        var vault = new SecretVault(paths);
        vault.put("api", "secret");
        var data = Files.readAllBytes(paths.vault());
        data[data.length - 1] ^= 1;
        Files.write(paths.vault(), data);
        assertThatThrownBy(() -> vault.put("other", "value")).isInstanceOf(A1exException.class);
        assertThat(Files.readAllBytes(paths.vault())).isEqualTo(data);
        Files.write(paths.vault(), new byte[3]);
        assertThatThrownBy(() -> new SecretVault(paths)).isInstanceOf(A1exException.class);
    }

    @Test
    void missingKeyIsNeverSilentlyReplaced() throws Exception {
        var paths = new DataDirectoryLayout(root);
        new SecretVault(paths).put("key", "value");
        Files.delete(paths.key());
        assertThatThrownBy(() -> new SecretVault(paths)).isInstanceOf(A1exException.class);
        assertThat(paths.key()).doesNotExist();
    }

    @Test
    void concurrentInstancesDoNotLoseWrites() {
        var paths = new DataDirectoryLayout(root);
        var a = new SecretVault(paths);
        var b = new SecretVault(paths);
        IntStream.range(0, 16).parallel().forEach(i -> (i % 2 == 0 ? a : b).put("key" + i, "值" + i));
        IntStream.range(0, 16).forEach(i -> assertThat(a.get("key" + i)).contains("值" + i));
    }
}
