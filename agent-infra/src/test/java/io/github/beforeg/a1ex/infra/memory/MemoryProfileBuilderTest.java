package io.github.beforeg.a1ex.infra.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 画像拼接：只收已确认记忆、按问题挑相关的、长度和条数都有上限。 */
@DisplayName("画像拼接")
class MemoryProfileBuilderTest {

    private static MemoryEntry entry(
            String id, MemoryKind kind, String content, Instant confirmedAt) {
        return new MemoryEntry(
                id,
                kind,
                content,
                MemoryStatus.CONFIRMED,
                confirmedAt.minusSeconds(60),
                confirmedAt);
    }

    @Test
    @DisplayName("没有记忆时画像为空")
    void emptyWhenNoMemories() {
        MemoryProfileBuilder.Profile profile = MemoryProfileBuilder.build("你好", List.of());

        assertThat(profile.isEmpty()).isTrue();
        assertThat(profile.memoryCount()).isZero();
    }

    @Test
    @DisplayName("按类型加标签，并带一句使用说明")
    void formatsKinds() {
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        List<MemoryEntry> memories =
                List.of(
                        entry("m1", MemoryKind.PREFERENCE, "用户喜欢简洁的回答", now),
                        entry("m2", MemoryKind.FACT, "用户在做 Java 项目", now));

        MemoryProfileBuilder.Profile profile = MemoryProfileBuilder.build("怎么回答比较好", memories);

        assertThat(profile.memoryCount()).isEqualTo(2);
        assertThat(profile.text())
                .startsWith("以下是用户已经确认的长期记忆")
                .contains("- 偏好：用户喜欢简洁的回答")
                .contains("- 事实：用户在做 Java 项目");
    }

    @Test
    @DisplayName("与问题字面更相关的记忆排在前面")
    void ranksByRelevance() {
        Instant earlier = Instant.parse("2026-12-01T09:00:00Z");
        Instant later = Instant.parse("2026-12-01T10:00:00Z");
        // 测试数据故意让事实更新，但问题只跟偏好相关
        List<MemoryEntry> memories =
                List.of(
                        entry("m1", MemoryKind.PREFERENCE, "用户喜欢简洁的回答", earlier),
                        entry("m2", MemoryKind.FACT, "用户在做 Java 项目", later));

        MemoryProfileBuilder.Profile profile = MemoryProfileBuilder.build("回答我时请保持简洁", memories);

        String text = profile.text();
        assertThat(text.indexOf("简洁的回答")).isLessThan(text.indexOf("Java 项目"));
    }

    @Test
    @DisplayName("问题无关时最近确认的排在前面")
    void fallsBackToRecency() {
        Instant earlier = Instant.parse("2026-12-01T09:00:00Z");
        Instant later = Instant.parse("2026-12-01T10:00:00Z");
        List<MemoryEntry> memories =
                List.of(
                        entry("m1", MemoryKind.FACT, "用户在做 Java 项目", earlier),
                        entry("m2", MemoryKind.PREFERENCE, "用户喜欢咖啡", later));

        MemoryProfileBuilder.Profile profile = MemoryProfileBuilder.build("今天天气如何", memories);

        String text = profile.text();
        assertThat(text.indexOf("用户喜欢咖啡")).isLessThan(text.indexOf("Java 项目"));
    }

    @Test
    @DisplayName("总字数不超过上限，装不下就截断")
    void capsLength() {
        List<MemoryEntry> memories = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            memories.add(
                    entry(
                            "m" + index,
                            MemoryKind.FACT,
                            "事实" + index + "：" + "很长的记忆内容".repeat(10),
                            Instant.parse("2026-12-01T10:00:00Z").plusSeconds(index)));
        }

        MemoryProfileBuilder.Profile profile = MemoryProfileBuilder.build("问题", memories);

        assertThat(profile.text().length()).isLessThanOrEqualTo(MemoryProfileBuilder.MAX_CHARS);
        assertThat(profile.memoryCount()).isPositive();
        assertThat(profile.memoryCount()).isLessThan(memories.size());
    }

    @Test
    @DisplayName("条数不超过上限")
    void capsCount() {
        List<MemoryEntry> memories = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            memories.add(
                    entry(
                            "m" + index,
                            MemoryKind.FACT,
                            "第" + index + "条",
                            Instant.parse("2026-12-01T10:00:00Z").plusSeconds(index)));
        }

        MemoryProfileBuilder.Profile profile = MemoryProfileBuilder.build("问题", memories);

        assertThat(profile.memoryCount()).isLessThanOrEqualTo(MemoryProfileBuilder.MAX_MEMORIES);
        assertThat(profile.memoryCount()).isEqualTo(MemoryProfileBuilder.MAX_MEMORIES);
    }
}
