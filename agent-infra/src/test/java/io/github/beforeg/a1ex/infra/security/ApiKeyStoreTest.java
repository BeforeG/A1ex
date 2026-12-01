package io.github.beforeg.a1ex.infra.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("API Key 存储")
class ApiKeyStoreTest {

    @Test
    @DisplayName("写入后能读回，文件里是明文 Key")
    void writesAndReads(@TempDir Path tempDir) throws Exception {
        ApiKeyStore store = new ApiKeyStore(tempDir.resolve(".a1ex"));
        String key = "sk-1234567890abcdefghijklmn";

        store.write(key);

        assertThat(store.isConfigured()).isTrue();
        assertThat(store.read()).contains(key);
        assertThat(Files.readString(store.file(), StandardCharsets.UTF_8)).contains(key);
    }

    @Test
    @DisplayName("清理后读不到")
    void clearRemovesKey(@TempDir Path tempDir) {
        ApiKeyStore store = new ApiKeyStore(tempDir);
        store.write("sk-abcdefghijklmnopqrstuvwx");

        store.clear();

        assertThat(store.isConfigured()).isFalse();
        assertThat(store.read()).isEmpty();
    }

    @Test
    @DisplayName("空 Key 直接拒绝，不写文件")
    void rejectsBlankKey(@TempDir Path tempDir) {
        ApiKeyStore store = new ApiKeyStore(tempDir);

        assertThatThrownBy(() -> store.write("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(store.file()).doesNotExist();
    }

    @Test
    @DisplayName("掩码只露出前 4 位与后 4 位")
    void masksKey() {
        assertThat(ApiKeyStore.mask("sk-1234567890abcdefghijklmn")).isEqualTo("sk-1…klmn");
        assertThat(ApiKeyStore.mask("short")).isEqualTo("****");
        assertThat(ApiKeyStore.mask(null)).isNull();
        assertThat(ApiKeyStore.mask("")).isNull();
    }

    @Test
    @DisplayName("Windows 上删掉 Everyone/Users 这类宽泛授权，应用自己仍能读")
    void removesBroadAcls(@TempDir Path tempDir) throws Exception {
        ApiKeyStore store = new ApiKeyStore(tempDir);
        store.write("sk-abcdefghijklmnopqrstuvwx");

        AclFileAttributeView view =
                Files.getFileAttributeView(store.file(), AclFileAttributeView.class);
        if (view == null) {
            return; // 非 Windows 文件系统，用 POSIX 权限兜底
        }

        for (AclEntry entry : view.getAcl()) {
            String principal = entry.principal().getName().toUpperCase(java.util.Locale.ROOT);
            assertThat(principal)
                    .as("不应保留 Everyone/Users/Authenticated Users")
                    .doesNotEndWith("\\EVERYONE")
                    .doesNotEndWith("\\USERS")
                    .doesNotEndWith("\\AUTHENTICATED USERS");
        }
        // 收紧后应用必须还能读到自己的 Key
        assertThat(store.read()).contains("sk-abcdefghijklmnopqrstuvwx");
    }

    @Test
    @DisplayName("内容损坏时报错并带上文件路径")
    void corruptFileFails(@TempDir Path tempDir) throws Exception {
        ApiKeyStore store = new ApiKeyStore(tempDir);
        Files.writeString(store.file(), "not json", StandardCharsets.UTF_8);

        assertThatThrownBy(store::read)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(ApiKeyStore.FILE_NAME);
    }
}
