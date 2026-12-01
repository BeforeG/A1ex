package io.github.beforeg.a1ex.app.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.langchain4j.model.chat.ChatModel;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import io.github.beforeg.a1ex.infra.memory.MemoryEntry;
import io.github.beforeg.a1ex.infra.memory.MemoryKind;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import io.github.beforeg.a1ex.infra.memory.MemoryStatus;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import io.github.beforeg.a1ex.infra.settings.SettingsRepository;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/** 记忆提取：只存待确认、过滤敏感内容、去重、开关与上限。 */
@DisplayName("记忆提取")
class MemoryExtractionServiceTest {

    @TempDir Path tempDir;

    private MemoryRepository memories;
    private MemorySettings memorySettings;
    private ChatModel chatModel;
    private MemoryExtractionService service;

    @BeforeEach
    void setUp() {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(tempDir.resolve("agent.db")));
        new DatabaseMigrator(dataSource).migrate();
        memories = new MemoryRepository(dataSource);
        memorySettings = new MemorySettings(new SettingsRepository(dataSource));

        chatModel = mock(ChatModel.class);
        ModelProvider provider = mock(ModelProvider.class);
        when(provider.chatModel(any())).thenReturn(chatModel);
        ModelSettingsResolver resolver = mock(ModelSettingsResolver.class);
        when(resolver.settings()).thenReturn(new ModelSettings("http://x", "sk-test", "m"));
        when(resolver.provider()).thenReturn(provider);
        service = new MemoryExtractionService(resolver, memories, memorySettings);
    }

    @Test
    @DisplayName("模型给出偏好和事实时存成待确认，确认列表仍为空")
    void savesPendingCandidates() {
        when(chatModel.chat(anyString()))
                .thenReturn(
                        "[{\"kind\":\"preference\",\"content\":\"用户喜欢简洁的回答\"},"
                                + "{\"kind\":\"fact\",\"content\":\"用户在做 Java 项目\"}]");

        int saved = service.extract("以后回答简洁点", "好的，我会简洁一些");

        assertThat(saved).isEqualTo(2);
        assertThat(memories.listByStatus(MemoryStatus.PENDING))
                .extracting(MemoryEntry::kind)
                .containsExactlyInAnyOrder(MemoryKind.PREFERENCE, MemoryKind.FACT);
        assertThat(memories.listConfirmed()).isEmpty();
    }

    @Test
    @DisplayName("含密钥的候选整条丢弃")
    void dropsSensitiveCandidates() {
        when(chatModel.chat(anyString()))
                .thenReturn(
                        "[{\"kind\":\"fact\",\"content\":\"用户的 key 是 sk-abcdefghijklmnop1234\"},"
                                + "{\"kind\":\"preference\",\"content\":\"用户喜欢先看结论\"}]");

        int saved = service.extract("我的 key 是 sk-abcdefghijklmnop1234", "收到，不会记录");

        assertThat(saved).isEqualTo(1);
        assertThat(memories.listByStatus(MemoryStatus.PENDING))
                .extracting(MemoryEntry::content)
                .containsExactly("用户喜欢先看结论");
    }

    @Test
    @DisplayName("相同内容重复提取只存一次")
    void dedupesContent() {
        when(chatModel.chat(anyString()))
                .thenReturn("[{\"kind\":\"preference\",\"content\":\"用户喜欢简洁的回答\"}]");

        assertThat(service.extract("说简单点", "好的")).isEqualTo(1);
        assertThat(service.extract("说简单点", "好的")).isZero();
        assertThat(memories.listByStatus(MemoryStatus.PENDING)).hasSize(1);
    }

    @Test
    @DisplayName("模型返回乱码或空数组时什么也不存")
    void ignoresUnparsableOutput() {
        when(chatModel.chat(anyString())).thenReturn("好的，我记住了", "[]", "");

        assertThat(service.extract("你好", "你好")).isZero();
        assertThat(service.extract("你好", "你好")).isZero();
        assertThat(service.extract("你好", "你好")).isZero();
        assertThat(memories.list()).isEmpty();
    }

    @Test
    @DisplayName("待确认记忆达到上限后不再调用模型")
    void stopsWhenPendingIsFull() {
        for (int index = 0; index < MemoryExtractionService.MAX_PENDING; index++) {
            memories.savePending(MemoryKind.FACT, "事实" + index);
        }

        int saved = service.extract("还能记吗", "可以");

        assertThat(saved).isZero();
        verify(chatModel, never()).chat(anyString());
    }

    @Test
    @DisplayName("总开关关掉后不调用模型、不产生记忆")
    void respectsSwitch() {
        memorySettings.setEnabled(false);

        assertThat(service.extract("记住我喜欢咖啡", "好的")).isZero();

        verify(chatModel, never()).chat(anyString());
        assertThat(memories.list()).isEmpty();
    }

    @Test
    @DisplayName("模型调用失败不抛异常，也不存东西")
    void survivesModelFailure() {
        when(chatModel.chat(anyString())).thenThrow(new RuntimeException("网络错误"));

        assertThat(service.extract("你好", "你好")).isZero();
        assertThat(memories.list()).isEmpty();
    }
}
