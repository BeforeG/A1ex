package io.github.beforeg.a1ex.infra.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.core.chat.MessageRole;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

@DisplayName("会话与消息存储")
class ConversationRepositoryTest {

    private record Repos(ConversationRepository conversations, MessageRepository messages) {}

    private static Repos create(Path databaseFile) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        new DatabaseMigrator(dataSource).migrate();
        return new Repos(new ConversationRepository(dataSource), new MessageRepository(dataSource));
    }

    @Test
    @DisplayName("消息顺序号连续，删除会话时消息级联删除")
    void appendsInOrderAndCascades(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));
        var conversation = repos.conversations().create("测试会话");

        repos.messages().append(conversation.id(), MessageRole.USER, "一", null, null, "complete");
        repos.messages()
                .append(conversation.id(), MessageRole.ASSISTANT, "二", "想法", null, "complete");
        repos.messages().append(conversation.id(), MessageRole.USER, "三", null, null, "complete");

        var messages = repos.messages().listByConversation(conversation.id());
        assertThat(messages).hasSize(3);
        assertThat(messages).extracting(m -> m.seq()).containsExactly(1, 2, 3);
        assertThat(messages.get(1).thinking()).isEqualTo("想法");

        repos.conversations().delete(conversation.id());

        assertThat(repos.messages().listByConversation(conversation.id())).isEmpty();
        assertThat(repos.conversations().find(conversation.id())).isEmpty();
    }

    @Test
    @DisplayName("重复打开数据库后会话还在（重启后能继续对话）")
    void survivesNewConnection(@TempDir Path tempDir) {
        Path databaseFile = tempDir.resolve("agent.db");
        Repos first = create(databaseFile);
        var conversation = first.conversations().create("重启前的会话");
        first.messages()
                .append(conversation.id(), MessageRole.USER, "还要记得我", null, null, "complete");

        Repos second = create(databaseFile);

        assertThat(second.conversations().find(conversation.id())).isPresent();
        assertThat(second.messages().listByConversation(conversation.id()))
                .extracting(m -> m.content())
                .containsExactly("还要记得我");
    }

    @Test
    @DisplayName("最近消息只取最后 N 条")
    void listRecentKeepsTail(@TempDir Path tempDir) {
        Repos repos = create(tempDir.resolve("agent.db"));
        var conversation = repos.conversations().create("长会话");
        for (int i = 0; i < 10; i++) {
            repos.messages()
                    .append(conversation.id(), MessageRole.USER, "第" + i, null, null, "complete");
        }

        var recent = repos.messages().listRecent(conversation.id(), 3);

        assertThat(recent).extracting(m -> m.content()).containsExactly("第7", "第8", "第9");
    }
}
