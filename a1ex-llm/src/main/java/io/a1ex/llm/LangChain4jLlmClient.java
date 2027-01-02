package io.a1ex.llm;

import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.*;
import dev.langchain4j.model.openai.*;
import io.a1ex.common.model.AuthMode;
import io.a1ex.common.model.ProviderType;
import io.a1ex.storage.ProviderCredentials;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class LangChain4jLlmClient implements LlmClient {
    private final ProviderCredentials credentials;

    public LangChain4jLlmClient(ProviderCredentials credentials) {
        this.credentials = credentials;
    }

    private ProviderCredentials.Secrets secrets(Request r) {
        var value = credentials.get(r.provider().id());
        if (r.provider().authMode() == AuthMode.API_KEY && value.apiKey().isBlank()) {
            throw ModelFailure.missingKey();
        }
        return value;
    }

    @Override
    public String complete(Request r) {
        var key = secrets(r);
        var options = ReasoningOptions.forRequest(r);
        var builder = OpenAiChatModel.builder().customParameters(options.parameters()).sendThinking(options.replay()).baseUrl(ProviderConnectionTester.base(r.provider()))
                .modelName(r.profile().modelId()).customHeaders(key.headers()).timeout(Duration.ofSeconds(30))
                .maxRetries(0);
        int limit = Math.min(1024, r.profile().maxOutputTokens());
        if (r.provider().providerType() == ProviderType.OPENAI) builder.maxCompletionTokens(limit);
        else builder.maxTokens(limit);
        if (!key.apiKey().isBlank()) builder.apiKey(key.apiKey());
        var answer = new StringBuilder();
        var split = new ThinkingStreamSplitter(answer::append, ignored -> {});
        try {
            split.accept(Objects.toString(builder.build().chat(r.messages()).aiMessage().text(), ""));
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw ModelFailure.classify(e);
        }
        split.finish();
        return answer.toString();
    }

    @Override
    public Result stream(Request r, Consumer<String> text, Consumer<String> thinking) {
        var key = secrets(r);
        var options = ReasoningOptions.forRequest(r);
        var builder = OpenAiStreamingChatModel.builder().customParameters(options.parameters()).baseUrl(ProviderConnectionTester.base(r.provider()))
                .modelName(r.profile().modelId()).customHeaders(key.headers()).timeout(Duration.ofMinutes(2))
                .returnThinking(true).sendThinking(options.replay());
        if (r.provider().providerType() == ProviderType.OPENAI) builder.maxCompletionTokens(r.profile().maxOutputTokens());
        else builder.maxTokens(r.profile().maxOutputTokens());
        if (!key.apiKey().isBlank()) builder.apiKey(key.apiKey());
        var request = ChatRequest.builder().messages(r.messages());
        if (!r.tools().isEmpty() && r.profile().supportsTools()) request.toolSpecifications(r.tools());
        var future = new CompletableFuture<Result>();
        var handle = new AtomicReference<StreamingHandle>();
        var split = new ThinkingStreamSplitter(text, thinking);
        var handler = new StreamingChatResponseHandler() {
            private boolean active(StreamingHandle h) {
                handle.set(h);
                if (!future.isDone()) return true;
                h.cancel();
                return false;
            }

            @Override public void onPartialResponse(PartialResponse part, PartialResponseContext ctx) {
                if (active(ctx.streamingHandle())) split.accept(part.text());
            }
            @Override public void onPartialThinking(PartialThinking part, PartialThinkingContext ctx) {
                if (active(ctx.streamingHandle())) thinking.accept(part.text());
            }
            @Override public void onPartialToolCall(PartialToolCall part, PartialToolCallContext ctx) {
                active(ctx.streamingHandle());
            }
            @Override public void onCompleteResponse(ChatResponse response) {
                if (future.isDone()) return;
                split.finish();
                var usage = response.tokenUsage();
                future.complete(new Result(response.aiMessage(),
                        usage == null ? 0 : Objects.requireNonNullElse(usage.inputTokenCount(), 0),
                        usage == null ? 0 : Objects.requireNonNullElse(usage.outputTokenCount(), 0)));
            }
            @Override public void onError(Throwable error) {
                future.completeExceptionally(ModelFailure.classify(error));
            }
        };
        try {
            builder.build().chat(request.build(), handler);
            return future.get(150, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (CancellationException e) {
            throw e;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            throw ModelFailure.classify(e);
        } finally {
            if (future.cancel(true) && handle.get() != null) handle.get().cancel();
        }
    }
}
