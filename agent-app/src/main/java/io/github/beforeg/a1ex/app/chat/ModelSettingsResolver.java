package io.github.beforeg.a1ex.app.chat;

import io.github.beforeg.a1ex.core.model.ModelCapabilities;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.infra.security.ApiKeyStore;
import io.github.beforeg.a1ex.infra.settings.SettingsKeys;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import org.springframework.stereotype.Service;

/** 把「设置里的模型配置 + 本地 Key」组装成可以调用的模型设置。 */
@Service
public class ModelSettingsResolver {

    private final SettingsRepository settings;
    private final ApiKeyStore apiKeyStore;
    private final ModelProvider modelProvider;

    public ModelSettingsResolver(
            SettingsRepository settings, ApiKeyStore apiKeyStore, ModelProvider modelProvider) {
        this.settings = settings;
        this.apiKeyStore = apiKeyStore;
        this.modelProvider = modelProvider;
    }

    /**
     * 当前的模型设置。
     *
     * @throws IllegalStateException 还没有配置 Key
     */
    public ModelSettings settings() {
        String apiKey =
                apiKeyStore
                        .read()
                        .orElseThrow(
                                () -> new IllegalStateException("还没有配置 API Key，请先到设置页填写并测试连接"));
        return new ModelSettings(
                settings.getOrDefault(SettingsKeys.MODEL_BASE_URL, SettingsKeys.DEFAULT_BASE_URL),
                apiKey,
                settings.getOrDefault(SettingsKeys.MODEL_NAME, SettingsKeys.DEFAULT_MODEL_NAME));
    }

    public ModelProvider provider() {
        return modelProvider;
    }

    /** 当前模型的能力标记。 */
    public ModelCapabilities capabilities() {
        return modelProvider.capabilities(settings());
    }
}
