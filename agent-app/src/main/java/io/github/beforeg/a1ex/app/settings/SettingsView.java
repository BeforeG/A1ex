package io.github.beforeg.a1ex.app.settings;

import java.util.List;

/**
 * 设置页需要的全部信息（不含明文 Key）。
 *
 * @param configDir 配置目录
 * @param dataDir 当前数据目录
 * @param dataDirUnderCloudSync 数据目录是否在云同步目录里
 * @param baseUrl 模型接口地址
 * @param modelName 模型名
 * @param apiKeyConfigured 是否已经配置 Key
 * @param apiKeyMasked Key 的掩码，未配置时为 {@code null}
 * @param workspaces 已授权的工作区
 * @param wizardCompleted 首次启动向导是否完成
 */
public record SettingsView(
        String configDir,
        String dataDir,
        boolean dataDirUnderCloudSync,
        String baseUrl,
        String modelName,
        boolean apiKeyConfigured,
        String apiKeyMasked,
        List<String> workspaces,
        boolean wizardCompleted) {}
