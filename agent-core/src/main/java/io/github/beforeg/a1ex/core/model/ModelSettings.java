package io.github.beforeg.a1ex.core.model;

import java.util.Objects;

/**
 * 调用模型所需的设置。
 *
 * <p>只在这里短暂持有明文 Key，界面永远拿不到它。
 *
 * @param baseUrl 接口地址，例如 {@code https://api.deepseek.com}
 * @param apiKey 模型 Key
 * @param modelName 模型名
 */
public record ModelSettings(String baseUrl, String apiKey, String modelName) {

    public ModelSettings {
        Objects.requireNonNull(baseUrl, "baseUrl");
        Objects.requireNonNull(apiKey, "apiKey");
        Objects.requireNonNull(modelName, "modelName");
    }

    /** 去掉前后的空白；地址结尾的斜杠也去掉，避免拼出 {@code //chat/completions}。 */
    public ModelSettings normalized() {
        String url = baseUrl.trim();
        while (url.length() > 1 && url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return new ModelSettings(url, apiKey.trim(), modelName.trim());
    }
}
