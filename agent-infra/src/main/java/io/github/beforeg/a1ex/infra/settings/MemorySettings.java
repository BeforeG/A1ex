package io.github.beforeg.a1ex.infra.settings;

/**
 * 长期记忆总开关。
 *
 * <p>存在 {@code setting} 表里，默认开启。关掉后不再提取新记忆、也不会把已确认的记忆注入对话； 已有记忆保留，重新打开即可继续用。
 */
public final class MemorySettings {

    private final SettingsRepository settings;

    public MemorySettings(SettingsRepository settings) {
        this.settings = settings;
    }

    /** 开关是否打开；没设置过按默认开启处理。 */
    public boolean isEnabled() {
        return Boolean.parseBoolean(
                settings.getOrDefault(
                        SettingsKeys.MEMORY_ENABLED, SettingsKeys.DEFAULT_MEMORY_ENABLED));
    }

    /** 打开或关闭长期记忆。 */
    public void setEnabled(boolean enabled) {
        settings.put(SettingsKeys.MEMORY_ENABLED, Boolean.toString(enabled));
    }
}
