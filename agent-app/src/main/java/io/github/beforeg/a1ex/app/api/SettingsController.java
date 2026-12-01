package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.settings.DirectoryListing;
import io.github.beforeg.a1ex.app.settings.SettingsService;
import io.github.beforeg.a1ex.app.settings.SettingsView;
import io.github.beforeg.a1ex.infra.model.ConnectionTestResult;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 设置页的接口。
 *
 * <p>所有接口都在 {@code /api} 下，需要会话 Cookie（见 {@code LocalAccessFilter}）；只有 {@code /api/health} 是免会话的。
 */
@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final SettingsService settings;

    public SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    /** 全部设置。 */
    @GetMapping
    public SettingsView view() {
        return settings.view();
    }

    /** 保存模型地址与名字。 */
    @PutMapping("/model")
    public SettingsView saveModel(@RequestBody ModelRequest request) {
        settings.saveModel(request.baseUrl(), request.modelName());
        return settings.view();
    }

    /** 保存 API Key（只进不出，返回里只有掩码）。 */
    @PutMapping("/api-key")
    public SettingsView saveApiKey(@RequestBody ApiKeyRequest request) {
        settings.saveApiKey(request.apiKey());
        return settings.view();
    }

    /** 删除 API Key。 */
    @DeleteMapping("/api-key")
    public SettingsView clearApiKey() {
        settings.clearApiKey();
        return settings.view();
    }

    /** 测试模型连接，结果分类告诉用户是 Key 问题还是网络问题。 */
    @PostMapping("/test-connection")
    public ConnectionTestResult testConnection() {
        return settings.testConnection();
    }

    /** 当前工作区列表。 */
    @GetMapping("/workspaces")
    public Map<String, List<String>> workspaces() {
        return Map.of(
                "workspaces", settings.workspaces().stream().map(path -> path.toString()).toList());
    }

    /** 加入工作区。 */
    @PostMapping("/workspaces")
    public Map<String, List<String>> addWorkspace(@RequestBody PathRequest request) {
        return Map.of(
                "workspaces",
                settings.addWorkspace(request.path()).stream()
                        .map(path -> path.toString())
                        .toList());
    }

    /** 移除工作区。 */
    @PostMapping("/workspaces/remove")
    public Map<String, List<String>> removeWorkspace(@RequestBody PathRequest request) {
        return Map.of(
                "workspaces",
                settings.removeWorkspace(request.path()).stream()
                        .map(path -> path.toString())
                        .toList());
    }

    /** 更换数据目录（重启后生效）。 */
    @PostMapping("/data-directory")
    public SettingsService.DataDirectoryChange switchDataDirectory(
            @RequestBody PathRequest request) {
        return settings.switchDataDirectory(request.path());
    }

    /** 浏览目录，供设置页选择数据目录与工作区。 */
    @GetMapping("/directories")
    public DirectoryListing directories(
            @RequestParam(name = "path", required = false) String path) {
        return settings.listDirectories(path);
    }

    /**
     * 模型设置请求。
     *
     * @param baseUrl 接口地址
     * @param modelName 模型名
     */
    public record ModelRequest(String baseUrl, String modelName) {}

    /**
     * 保存 Key 的请求。
     *
     * @param apiKey 明文 Key
     */
    public record ApiKeyRequest(String apiKey) {}

    /**
     * 只带路径的请求。
     *
     * @param path 绝对路径
     */
    public record PathRequest(String path) {}
}
