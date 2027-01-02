package io.a1ex.llm;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.*;
import io.a1ex.common.model.ModelProfile;
import io.a1ex.common.model.ReasoningEffort;
import io.a1ex.common.model.ProviderConfig;
import java.util.List;
import java.util.function.Consumer;

@FunctionalInterface
public interface LlmClient {
    record Request(ProviderConfig provider, ModelProfile profile, List<ChatMessage> messages,
                   List<ToolSpecification> tools, ReasoningEffort reasoningEffort) {
        public Request(ProviderConfig provider, ModelProfile profile, List<ChatMessage> messages,
                       List<ToolSpecification> tools) {
            this(provider, profile, messages, tools, null);
        }
    }
    record Result(AiMessage message, int promptTokens, int completionTokens) {}

    Result stream(Request request, Consumer<String> text, Consumer<String> thinking);

    default String complete(Request request) {
        return stream(request, ignored -> {}, ignored -> {}).message().text();
    }
}
