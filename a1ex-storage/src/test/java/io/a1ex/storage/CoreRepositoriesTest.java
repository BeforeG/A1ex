package io.a1ex.storage;

import io.a1ex.common.error.A1exException;
import io.a1ex.common.model.*;
import io.a1ex.storage.repo.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;

class CoreRepositoriesTest extends DatabaseTest {
    @Test
    void failedProviderWriteKeepsPreviousVaultEntryAndDefault() {
        var vault = new SecretVault(new DataDirectoryLayout(root));
        var credentials = new ProviderCredentials(vault, providers);
        var first = providers.findDefault().orElseThrow();
        var original = new ProviderCredentials.Secrets("old-key", Map.of());
        credentials.save(first, original);
        var previous = providers.credentialRef(first.id());
        var invalid = new ProviderConfig(first.id(), null, first.providerType(), first.authMode(),
                first.baseUrl(), first.defaultModel(), Map.of(), null, true, true);
        assertThatThrownBy(() -> credentials.save(invalid, new ProviderCredentials.Secrets("new-key", Map.of())))
                .isInstanceOf(A1exException.class);
        assertThat(providers.findDefault()).contains(first);
        assertThat(providers.credentialRef(first.id())).isEqualTo(previous);
        assertThat(credentials.get(first.id())).isEqualTo(original);
    }

    @Test
    void conversationPersistsStructuredMessagesAndCompaction() {
        var workspaces = new WorkspaceRepository(db);
        var chats = new ConversationRepository(db);
        var messages = new MessageRepository(db);
        var workspace = new Workspace("w", "Test", root.toString(), "demo", ApprovalPolicy.ASK_BEFORE_RUN, NOW);
        workspaces.save(workspace);
        assertThat(workspaces.findByRoot(root.toString())).contains(workspace);
        var chat = new Conversation("c", "A", "w", "deepseek", "deepseek-chat", "a1ex-warm",
                List.of("r"), null, null, 100, 0, false, NOW, NOW);
        chats.save(chat);
        assertThat(chats.list("w", false)).containsExactly(chat);
        var message = new ChatMessage("m", "c", MessageRole.ASSISTANT, "中文", "thinking",
                List.of(new ToolCallRecord("t", "list", "{}", ToolRiskLevel.READ_ONLY, true, "ok", 35)),
                List.of(new RagCitation("d", "doc", 0, .4, "source")), 10, 4, NOW);
        messages.save(message);
        assertThat(messages.forConversation("c")).containsExactly(message);
        assertThat(chats.compact("c", "summary", "missing", 10)).isFalse();
        assertThat(chats.compact("c", "summary", "m", 10)).isTrue();
        var result = chats.find("c").orElseThrow();
        assertThat(result.summaryUpToMsgId()).isEqualTo("m");
        assertThat(result.compactedCount()).isEqualTo(1);
        assertThat(result.summaryText()).isEqualTo("summary");
        workspaces.delete("w");
        assertThat(chats.find("c").orElseThrow().workspaceId()).isNull();
        chats.delete("c");
        assertThat(messages.list()).isEmpty();
        assertThatThrownBy(() -> messages.save(message)).isInstanceOf(A1exException.class);
    }

    @Test
    void memoryAndTraitsSupportRecallAndValidation() {
        var memory = new MemoryRepository(db);
        var profile = new UserProfileRepository(db);
        var item = new MemoryItem("m", MemoryLayer.SEMANTIC, "Java 开发者", 4, .8, List.of("code"),
                true, null, new float[]{.2f, -.125f}, 0, null, NOW);
        memory.save(item);
        assertThat(memory.search(MemoryLayer.SEMANTIC, "java")).hasSize(1);
        assertThat(memory.search(MemoryLayer.EPISODIC, "")).isEmpty();
        assertThat(memory.recordAccess("m", NOW)).isTrue();
        var recalled = memory.find("m").orElseThrow();
        assertThat(recalled.accessCount()).isOne();
        assertThat(recalled.embedding()).containsExactly(.2f, -.125f);
        assertThat(recalled.tags()).containsExactly("code");
        assertThatThrownBy(() -> memory.save(new MemoryItem("x", MemoryLayer.SEMANTIC, "", 6, 1, null,
                false, null, null, 0, null, NOW))).isInstanceOf(A1exException.class);
        var trait = new UserProfileTrait("t", TraitCategory.INTEREST, "sport", "游泳", .9, 2, true, NOW);
        profile.save(trait);
        assertThat(profile.byCategory(TraitCategory.INTEREST)).containsExactly(trait);
        assertThat(profile.delete("t")).isTrue();
        assertThat(memory.delete("m")).isTrue();
    }

    @Test
    void approvalCanOnlyBeResolvedOnceAndAuditIsRedactedAtRest() {
        var approvals = new ToolApprovalRepository(db);
        var audit = new AuditLogRepository(db);
        var request = new ToolApprovalRequest("a", "run", "c", "t", "send", "email", "{}",
                ToolRiskLevel.EXTERNAL, ApprovalStatus.PENDING, null, NOW, null);
        approvals.save(request);
        assertThat(approvals.pending()).containsExactly(request);
        assertThat(approvals.resolve("a", ApprovalStatus.DENIED, "no", NOW)).isTrue();
        assertThat(approvals.resolve("a", ApprovalStatus.APPROVED, "yes", NOW)).isFalse();
        assertThat(approvals.pending()).isEmpty();
        assertThat(approvals.find("a").orElseThrow().status()).isEqualTo(ApprovalStatus.DENIED);
        audit.save(new AuditLogEntry("1", "send", "mail", "password=plaintext", false, NOW));
        assertThat(audit.recent(1).getFirst().details()).isEqualTo("password=****");
    }

    @Test
    void externalToolConfigsRoundTrip() {
        var servers = new McpServerRepository(db);
        var cli = new CliToolRepository(db);
        var server = new McpServerConfig("m", "local", McpTransport.STDIO, "java", List.of("-v"),
                Map.of("LANG", "zh"), null, false);
        var tool = new CliToolConfig("t", "test", "version", "java -version", ToolRiskLevel.COMMAND, 30, true);
        servers.save(server);
        cli.save(tool);
        assertThat(servers.find("m")).contains(server);
        assertThat(cli.list()).containsExactly(tool);
        assertThat(servers.delete("m")).isTrue();
        assertThat(cli.delete("t")).isTrue();
    }

    @Test
    void concurrentUsageIsAggregatedWithoutDecimalDrift() {
        var stats = new UsageStatRepository(db);
        var day = LocalDate.of(2026, 1, 1);
        IntStream.range(0, 20).parallel().forEach(i ->
                stats.add(new UsageStat("kimi", "k2", day, 4, 2, new BigDecimal("0.000013"))));
        assertThat(stats.list()).containsExactly(new UsageStat("kimi", "k2", day, 80, 40, new BigDecimal("0.000260")));
        assertThat(stats.delete("kimi", "k2", day)).isTrue();
    }
}
