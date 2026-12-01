package io.github.beforeg.a1ex.infra.settings;

/**
 * 知识库总开关。
 *
 * <p>存在 {@code setting} 表里，默认开启；关掉后聊天不再检索知识库，也不再发来源事件， 但已导入的文档和向量都保留，重新打开即可用。
 */
public final class KnowledgeSettings {

    private final SettingsRepository settings;

    public KnowledgeSettings(SettingsRepository settings) {
        this.settings = settings;
    }

    /** 开关是否打开；没设置过按默认开启处理。 */
    public boolean isEnabled() {
        return Boolean.parseBoolean(
                settings.getOrDefault(
                        SettingsKeys.KNOWLEDGE_ENABLED, SettingsKeys.DEFAULT_KNOWLEDGE_ENABLED));
    }

    /** 打开或关闭知识库。 */
    public void setEnabled(boolean enabled) {
        settings.put(SettingsKeys.KNOWLEDGE_ENABLED, Boolean.toString(enabled));
    }
}
