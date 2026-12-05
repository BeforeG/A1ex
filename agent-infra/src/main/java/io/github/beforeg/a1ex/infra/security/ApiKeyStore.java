package io.github.beforeg.a1ex.infra.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.beforeg.a1ex.infra.db.UserContext;
import io.github.beforeg.a1ex.infra.db.UserDatabaseRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * API Key 的本地存储。
 *
 * <p>首版把 Key 明文放在配置目录的 {@code secrets.json} 里，并把文件权限收紧到「只有当前用户可读写」：Windows 用 ACL， POSIX 用 600
 * 权限。密钥不回传前端、不写日志，界面只能看到掩码。
 */
public final class ApiKeyStore {

    /** 密钥文件名。 */
    public static final String FILE_NAME = "secrets.json";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path configDir;
    private final UserDatabaseRegistry registry;

    /** 单用户/测试用：Key 固定在配置目录。 */
    public ApiKeyStore(Path configDir) {
        this(configDir, null);
    }

    /**
     * 多用户用：按当前登录账号分文件。
     *
     * @param configDir 配置目录
     * @param registry 账号库注册表（判断哪个账号是第一个管理员）
     */
    public ApiKeyStore(Path configDir, UserDatabaseRegistry registry) {
        this.configDir =
                Objects.requireNonNull(configDir, "configDir").toAbsolutePath().normalize();
        this.registry = registry;
    }

    /** 当前账号的密钥文件：第一个管理员用配置目录里的旧文件，其他账号各用 users/&lt;id&gt;/secrets.json。 */
    public Path file() {
        String userId = UserContext.current().orElse(null);
        if (userId == null || registry == null || registry.isLegacyAdmin(userId)) {
            return configDir.resolve(FILE_NAME);
        }
        return configDir.resolve("users").resolve(userId).resolve(FILE_NAME);
    }

    /** 有没有配置 Key。 */
    public boolean isConfigured() {
        return read().isPresent();
    }

    /** 读取 Key。 */
    public Optional<String> read() {
        Path file = file();
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            Secrets secrets =
                    MAPPER.readValue(Files.readString(file, StandardCharsets.UTF_8), Secrets.class);
            if (secrets == null || secrets.apiKey() == null || secrets.apiKey().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(secrets.apiKey().trim());
        } catch (IOException e) {
            throw new IllegalStateException("secrets.json 内容无法解析：" + file, e);
        }
    }

    /**
     * 写入 Key 并收紧权限。
     *
     * @param apiKey 形如 {@code sk-...} 的密钥
     */
    public void write(String apiKey) {
        Objects.requireNonNull(apiKey, "apiKey");
        if (apiKey.isBlank()) {
            throw new IllegalArgumentException("API Key 不能为空");
        }
        try {
            Files.createDirectories(file().getParent());
            String json = MAPPER.writeValueAsString(new Secrets(apiKey.trim()));
            Path file = file();
            if (!Files.exists(file)) {
                try {
                    Files.createFile(file, createOwnerOnlyFileAttributes(file));
                } catch (FileAlreadyExistsException ignored) {
                    // 并发创建，交给下面的写入
                }
            }
            Files.writeString(file, json, StandardCharsets.UTF_8);
            restrictToCurrentUser(file);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "写入 secrets.json 失败：" + file() + "（" + e.getMessage() + "）", e);
        }
    }

    /** 删除已保存的 Key。 */
    public void clear() {
        try {
            Files.deleteIfExists(file());
        } catch (IOException e) {
            throw new IllegalStateException("删除 secrets.json 失败：" + file(), e);
        }
    }

    /**
     * 掩码展示，例如 {@code sk-a…9f2c}。
     *
     * @param apiKey 原始 Key，可为 {@code null}
     * @return 给界面看的掩码；未配置时返回 {@code null}
     */
    public static String mask(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return null;
        }
        String trimmed = apiKey.trim();
        if (trimmed.length() <= 10) {
            return "****";
        }
        return trimmed.substring(0, 4) + "…" + trimmed.substring(trimmed.length() - 4);
    }

    /** 创建文件时就用最严格的权限（Windows 上 ACL 在创建后设置）。 */
    private static FileAttribute<?>[] createOwnerOnlyFileAttributes(Path file) {
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-------");
            return new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(permissions)};
        }
        return new FileAttribute<?>[0];
    }

    /**
     * 收紧权限：删掉 Everyone、Users、Authenticated Users 这类宽泛授权，保留其余继承项（SYSTEM、Administrators、 当前用户）。不支持
     * ACL 的文件系统用 600 兜底。
     *
     * <p>不把 ACL 直接改写成「只有 owner」：Windows 上进程可能运行在受限令牌下（例如沙箱），只留 owner 反而会让应用
     * 自己读不了密钥文件。Administrators 与 SYSTEM 仍然可读，这是 NTFS 的固有行为，README 里已说明。
     */
    private static void restrictToCurrentUser(Path file) throws IOException {
        AclFileAttributeView aclView = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (aclView != null) {
            try {
                List<AclEntry> kept =
                        aclView.getAcl().stream()
                                .filter(entry -> !isBroadlyReadable(entry))
                                .toList();
                aclView.setAcl(kept);
                return;
            } catch (IOException e) {
                // 某些文件系统不支持设置 ACL，落到 POSIX 处理
            }
        }
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        }
    }

    /** 是否是「谁都能读」的授权项。 */
    private static boolean isBroadlyReadable(AclEntry entry) {
        String principal = entry.principal().getName().toUpperCase(java.util.Locale.ROOT);
        return principal.endsWith("\\EVERYONE")
                || principal.equals("EVERYONE")
                || principal.endsWith("\\USERS")
                || principal.endsWith("\\AUTHENTICATED USERS")
                || principal.equals("S-1-1-0")
                || principal.equals("S-1-5-32-545")
                || principal.equals("S-1-5-11");
    }

    /**
     * secrets.json 的结构。
     *
     * @param apiKey 模型接口的 Key
     */
    public record Secrets(String apiKey) {}
}
