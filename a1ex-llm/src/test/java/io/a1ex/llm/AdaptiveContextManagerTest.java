package io.a1ex.llm;

import io.a1ex.common.model.*;
import org.junit.jupiter.api.*;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class AdaptiveContextManagerTest extends Fixture {
    final ModelProfileRegistry profiles = new ModelProfileRegistry();

    AdaptiveContextManager manager(LlmClient llm) {
        return new AdaptiveContextManager(chats, messages, providers, personas, workspaces, profiles, llm, paths);
    }

    @BeforeEach void populate() {
        chats.save(new Conversation("c", "demo", null, "deepseek", "deepseek-chat", null, null, null,
                null, 0, 0, false, Instant.EPOCH, Instant.EPOCH));
        for (int i = 0; i < 6; i++) {
            messages.save(new ChatMessage("m" + i, "c", i % 2 == 0 ? MessageRole.USER : MessageRole.ASSISTANT,
                    "message " + i, null, null, null, 0, 0, Instant.EPOCH.plusSeconds(i)));
        }
    }

    @Test void catalogAndFallbackRespectContextOverride() {
        assertThat(profiles.catalog(providers.list())).hasSize(12);
        var reasoner = profiles.resolve(providers.find("deepseek").orElseThrow(), "deepseek-reasoner");
        assertThat(reasoner.supportsReasoning() && reasoner.supportsTools()).isTrue();
        assertThat(reasoner.softThreshold()).isEqualTo((int) ((65536 - 8192) * .72));
        var custom = profiles.resolve(new ProviderConfig("o", "O", ProviderType.OLLAMA, AuthMode.LOCAL_NONE,
                "http://localhost", "custom", Map.of(), 2048, true, false), null);
        assertThat(custom.contextWindow()).isEqualTo(2048);
        assertThat(custom.maxOutputTokens()).isLessThan(2048);
    }

    @Test void previousToolTurnsAreSummarizedWithoutInventingMessagePairs() {
        var manager = manager((r, t, h) -> { throw new AssertionError(); });
        var call = new ToolCallRecord("c1", "manage_schedule", "private-args", ToolRiskLevel.MUTATING,
                true, "private-output", 80, 30);
        messages.save(new ChatMessage("m7", "c", MessageRole.ASSISTANT, "done", "private-thinking",
                List.of(call), List.of(), 1, 1, Instant.now()));
        var c = manager.conversation("c");
        assertThat(manager.assemble(c, "", "").prompt().toString()).contains("manage_schedule (ok)").doesNotContain("private");
        var changed = new Conversation("c", c.title(), null, "deepseek", "deepseek-reasoner",
                null, null, null, null, 0, 0, false, c.createdAt(), c.updatedAt());
        var prompt = manager.assemble(changed, "", "").prompt();
        assertThat(prompt.toString()).contains("manage_schedule (ok)").doesNotContain("private");
        assertThat(prompt).noneMatch(m -> m instanceof dev.langchain4j.data.message.AiMessage);
    }

    @Test void rollingSummaryTracksUncompactedHalfAndInjectsLayers() {
        var manager = manager((r, t, h) -> new LlmClient.Result(dev.langchain4j.data.message.AiMessage.from("摘要"), 3, 2));
        assertThat(manager.compact("c", false).compacted()).isFalse();
        assertThat(manager.compact("c", true).summaryText()).isEqualTo("摘要");
        var c = manager.conversation("c");
        assertThat(c.summaryUpToMsgId()).isEqualTo("m2");
        var ctx = manager.assemble(c, "memory-layer", "rag-layer");
        assertThat(ctx.prompt()).hasSize(4);
        assertThat(ctx.prompt().getFirst().toString()).contains("SOUL", "memory-layer", "rag-layer", "摘要");
        assertThat(ctx.prompt().toString()).doesNotContain("message 1");
        manager.compact("c", true);
        assertThat(manager.conversation("c").summaryUpToMsgId()).isEqualTo("m3");
    }

    @Test void oversizedHistoryFallsBackToExtractiveSummaryAndBoundsPrompt() {
        var manager = manager((r, t, h) -> { throw new IllegalStateException(); });
        messages.save(new ChatMessage("last", "c", MessageRole.USER, "文".repeat(70000), null,
                null, null, 0, 0, Instant.now()));
        var result = manager.compact("c", false);
        assertThat(result.compacted()).isTrue();
        assertThat(result.summaryText()).contains("message 0");
        assertThat(result.afterTokens()).isLessThanOrEqualTo(65536 - 8192);
        assertThat(AdaptiveContextManager.trim("1234567890", 7)).isEqualTo("12...90");
    }
}
