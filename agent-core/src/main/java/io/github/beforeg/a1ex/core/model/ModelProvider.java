package io.github.beforeg.a1ex.core.model;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;

/**
 * 模型接入点：按用户的设置给出可用的模型客户端，并声明能力。
 *
 * <p>换一家服务只需要再写一个实现；思考字段、图片格式这些厂商差异都收在实现里，调用方只看 {@link ModelCapabilities}。
 */
public interface ModelProvider {

    /** 提供方标识，例如 {@code deepseek}。 */
    String id();

    /** 该设置下模型的能力。 */
    ModelCapabilities capabilities(ModelSettings settings);

    /** 非流式对话模型（计划任务、摘要等用）。 */
    ChatModel chatModel(ModelSettings settings);

    /** 流式对话模型（聊天用）。 */
    StreamingChatModel streamingChatModel(ModelSettings settings);
}
