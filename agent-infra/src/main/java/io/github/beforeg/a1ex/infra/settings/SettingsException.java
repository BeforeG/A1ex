package io.github.beforeg.a1ex.infra.settings;

/** 配置读写失败。 */
public class SettingsException extends RuntimeException {

    public SettingsException(String message, Throwable cause) {
        super(message, cause);
    }
}
