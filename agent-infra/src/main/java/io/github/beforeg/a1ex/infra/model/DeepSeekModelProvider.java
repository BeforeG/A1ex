package io.github.beforeg.a1ex.infra.model;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import io.github.beforeg.a1ex.core.model.ModelCapabilities;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import java.time.Duration;
import java.util.Objects;

/**
 * DeepSeek（OpenAI 兼容接口）的模型接入实现。
 *
 * <p>关键点是思考字段：请求要带 {@code returnThinking(true)} 才会拿到 {@code reasoning_content}，带上 {@code
 * sendThinking(true)} 才会把历史轮次的思考内容回传——DeepSeek 在带 {@code tools} 时若丢掉 {@code reasoning_content}
 * 会直接返回 400（见任务书「必须测试的坑」）。重试交给上层服务，这里 {@code maxRetries(0)}，避免一次请求被放大成多次计费。
 */
public final class DeepSeekModelProvider implements ModelProvider {

    /** 提供方标识。 */
    public static final String ID = "deepseek";

    /** DeepSeek 默认接口地址。 */
    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com";

    /** 默认模型名。 */
    public static final String DEFAULT_MODEL_NAME = "deepseek-flash";

    /** deepseek-flash 的上下文窗口（token）。 */
    private static final int CONTEXT_WINDOW_TOKENS = 131_072;

    private static final Duration TIMEOUT = Duration.ofMinutes(5);

    @Override
    public String id() {
        return ID;
    }

    @Override
    public ModelCapabilities capabilities(ModelSettings settings) {
        // deepseek-flash：支持工具调用、图片输入与思考内容
        return new ModelCapabilities(true, true, true, CONTEXT_WINDOW_TOKENS);
    }

    @Override
    public ChatModel chatModel(ModelSettings settings) {
        ModelSettings normalized = requireUsable(settings);
        return OpenAiChatModel.builder()
                .baseUrl(normalized.baseUrl())
                .apiKey(normalized.apiKey())
                .modelName(normalized.modelName())
                .returnThinking(true)
                .sendThinking(true)
                .maxRetries(0)
                .timeout(TIMEOUT)
                .build();
    }

    @Override
    public StreamingChatModel streamingChatModel(ModelSettings settings) {
        ModelSettings normalized = requireUsable(settings);
        return OpenAiStreamingChatModel.builder()
                .baseUrl(normalized.baseUrl())
                .apiKey(normalized.apiKey())
                .modelName(normalized.modelName())
                .returnThinking(true)
                .sendThinking(true)
                .timeout(TIMEOUT)
                .build();
    }

    private static ModelSettings requireUsable(ModelSettings settings) {
        Objects.requireNonNull(settings, "settings");
        ModelSettings normalized = settings.normalized();
        if (normalized.apiKey().isBlank()) {
            throw new IllegalArgumentException("还没有配置 API Key");
        }
        if (normalized.baseUrl().isBlank()) {
            throw new IllegalArgumentException("接口地址为空");
        }
        return normalized;
    }
}
