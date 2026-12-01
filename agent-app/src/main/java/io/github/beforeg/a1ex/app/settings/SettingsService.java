package io.github.beforeg.a1ex.app.settings;

import io.github.beforeg.a1ex.infra.config.BootstrapConfigStore;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.config.DataDirectoryMover;
import io.github.beforeg.a1ex.infra.config.WorkspaceValidator;
import io.github.beforeg.a1ex.infra.model.ConnectionTestResult;
import io.github.beforeg.a1ex.infra.model.ModelConnectionTester;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.SettingsKeys;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import io.github.beforeg.a1ex.infra.settings.WorkspaceStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

/** 设置页的业务逻辑：模型、Key、数据目录、工作区。 */
@Service
public class SettingsService {

    private static final int MAX_DIRECTORY_ENTRIES = 500;

    private final Path configDir;
    private final DataDirectory dataDirectory;
    private final SettingsRepository settings;
    private final ApiKeyStore apiKeyStore;
    private final WorkspaceStore workspaceStore;
    private final WorkspaceValidator workspaceValidator;
    private final DataDirectoryMover dataDirectoryMover;
    private final BootstrapConfigStore bootstrap;
    private final ModelConnectionTester connectionTester;

    public SettingsService(
            Path a1exConfigDir,
            DataDirectory dataDirectory,
            SettingsRepository settings,
            ApiKeyStore apiKeyStore,
            WorkspaceStore workspaceStore,
            WorkspaceValidator workspaceValidator,
            DataDirectoryMover dataDirectoryMover,
            BootstrapConfigStore bootstrapConfigStore,
            ModelConnectionTester connectionTester) {
        this.configDir = a1exConfigDir;
        this.dataDirectory = dataDirectory;
        this.settings = settings;
        this.apiKeyStore = apiKeyStore;
        this.workspaceStore = workspaceStore;
        this.workspaceValidator = workspaceValidator;
        this.dataDirectoryMover = dataDirectoryMover;
        this.bootstrap = bootstrapConfigStore;
        this.connectionTester = connectionTester;
    }

    /** 当前设置（不含明文 Key）。 */
    public SettingsView view() {
        Optional<String> apiKey = apiKeyStore.read();
        return new SettingsView(
                configDir.toString(),
                dataDirectory.root().toString(),
                dataDirectory.isUnderCloudSyncFolder(),
                baseUrl(),
                modelName(),
                apiKey.isPresent(),
                ApiKeyStore.mask(apiKey.orElse(null)),
                workspaces().stream().map(Path::toString).toList(),
                isWizardCompleted());
    }

    /** 保存模型的地址与名字。 */
    public void saveModel(String baseUrl, String modelName) {
        String normalizedBaseUrl = requireHttpUrl(baseUrl);
        String normalizedModelName = requireNonBlank(modelName, "模型名");
        settings.put(SettingsKeys.MODEL_BASE_URL, normalizedBaseUrl);
        settings.put(SettingsKeys.MODEL_NAME, normalizedModelName);
    }

    /** 保存 API Key，并标记首次启动向导完成。 */
    public void saveApiKey(String apiKey) {
        apiKeyStore.write(apiKey);
        settings.put(SettingsKeys.WIZARD_COMPLETED, "true");
    }

    /** 删除 API Key。 */
    public void clearApiKey() {
        apiKeyStore.clear();
    }

    /** 用已保存的 Key 测试连接。 */
    public ConnectionTestResult testConnection() {
        return connectionTester.test(baseUrl(), apiKeyStore.read().orElse(null));
    }

    /** 当前工作区。 */
    public List<Path> workspaces() {
        return workspaceStore.list();
    }

    /** 加入工作区，路径必须存在且不能与配置/数据目录有包含关系。 */
    public List<Path> addWorkspace(String rawPath) {
        Path workspace = requirePath(rawPath, "工作区路径");
        workspaceValidator.validate(workspace);
        return workspaceStore.add(workspace);
    }

    /** 移除工作区。 */
    public List<Path> removeWorkspace(String rawPath) {
        return workspaceStore.remove(requirePath(rawPath, "工作区路径"));
    }

    /**
     * 更换数据目录：复制、校验、改写 bootstrap.json。
     *
     * <p>当前进程仍用旧目录，界面要提示「重启后生效」。
     *
     * @param rawPath 新的数据目录
     * @return 切换结果
     */
    public DataDirectoryChange switchDataDirectory(String rawPath) {
        Path target = requirePath(rawPath, "数据目录");
        if (Files.exists(target) && !Files.isDirectory(target)) {
            throw new IllegalArgumentException("这个位置已经被文件占用：" + target);
        }
        DataDirectoryMover.DataDirectoryMoveResult result =
                dataDirectoryMover.switchTo(dataDirectory, DataDirectory.of(target));
        return new DataDirectoryChange(
                result.target().root().toString(),
                true,
                result.filesCopied(),
                result.bytesCopied());
    }

    /** 浏览目录，默认从用户主目录开始。 */
    public DirectoryListing listDirectories(String rawPath) {
        Path directory =
                rawPath == null || rawPath.isBlank()
                        ? Path.of(System.getProperty("user.home"))
                        : requirePath(rawPath, "目录");
        if (!Files.isDirectory(directory)) {
            throw new IllegalArgumentException("不是目录：" + directory);
        }
        Path parent = directory.getParent();
        List<DirectoryListing.DirectoryEntry> entries;
        try (Stream<Path> children = Files.list(directory)) {
            entries =
                    children.filter(Files::isDirectory)
                            .sorted(
                                    Comparator.comparing(
                                            path -> path.getFileName().toString().toLowerCase()))
                            .limit(MAX_DIRECTORY_ENTRIES)
                            .map(path ->
                                    new DirectoryListing.DirectoryEntry(
                                            path.getFileName().toString(), path.toString()))
                            .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("读取目录失败：" + directory, e);
        }
        return new DirectoryListing(
                directory.toString(), parent == null ? null : parent.toString(), entries);
    }

    private String baseUrl() {
        return settings.getOrDefault(SettingsKeys.MODEL_BASE_URL, SettingsKeys.DEFAULT_BASE_URL);
    }

    private String modelName() {
        return settings.getOrDefault(SettingsKeys.MODEL_NAME, SettingsKeys.DEFAULT_MODEL_NAME);
    }

    private boolean isWizardCompleted() {
        return Boolean.parseBoolean(settings.getOrDefault(SettingsKeys.WIZARD_COMPLETED, "false"));
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + "不能为空");
        }
        return value.trim();
    }

    private static String requireHttpUrl(String value) {
        String trimmed = requireNonBlank(value, "接口地址");
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw new IllegalArgumentException("接口地址必须以 http:// 或 https:// 开头：" + trimmed);
        }
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static Path requirePath(String rawPath, String field) {
        String trimmed = requireNonBlank(rawPath, field);
        return Path.of(trimmed).toAbsolutePath().normalize();
    }

    /**
     * 数据目录切换结果。
     *
     * @param dataDir 新的数据目录
     * @param restartRequired 是否需要重启才生效
     * @param filesCopied 复制的文件数
     * @param bytesCopied 复制的字节数
     */
    public record DataDirectoryChange(
            String dataDir, boolean restartRequired, int filesCopied, long bytesCopied) {}
}
