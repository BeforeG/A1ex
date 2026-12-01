package io.github.beforeg.a1ex.infra.memory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 把已确认的记忆拼成注入给模型的「画像」提示。
 *
 * <p>两条约束：
 *
 * <ul>
 *   <li><b>有长度上限</b>：最多 {@link #MAX_CHARS} 字、{@link #MAX_MEMORIES} 条，避免把上下文挤爆；
 *   <li><b>优先挑相关的</b>：按问题与记忆的字面重合度排序（第二字窗口），再按确认时间，问题无关时自然退化成最近确认的优先。
 * </ul>
 *
 * <p>只接收已确认的记忆——待确认和已拒绝的根本不会传进来。
 */
public final class MemoryProfileBuilder {

    /** 画像提示的最大字数。 */
    public static final int MAX_CHARS = 800;

    /** 最多注入多少条记忆。 */
    public static final int MAX_MEMORIES = 30;

    private static final String HEADER = "以下是用户已经确认的长期记忆，回答时请照顾这些偏好和背景，不要主动复述：";

    /**
     * 生成好的画像。
     *
     * @param text 提示正文；没有可用记忆时为空串
     * @param memoryCount 实际写进提示的记忆条数
     */
    public record Profile(String text, int memoryCount) {

        /** 是否没有可注入的内容。 */
        public boolean isEmpty() {
            return text == null || text.isBlank();
        }
    }

    private MemoryProfileBuilder() {}

    /**
     * 生成画像提示。
     *
     * @param question 用户当前问题，可以为空
     * @param confirmed 已确认的记忆
     * @return 画像；没有记忆时 {@link Profile#isEmpty()} 为真
     */
    public static Profile build(String question, List<MemoryEntry> confirmed) {
        if (confirmed == null || confirmed.isEmpty()) {
            return new Profile("", 0);
        }
        List<MemoryEntry> ordered = rank(question, confirmed);
        StringBuilder text = new StringBuilder(HEADER);
        int count = 0;
        for (MemoryEntry entry : ordered) {
            if (count >= MAX_MEMORIES) {
                break;
            }
            String line = "\n- " + label(entry.kind()) + "：" + entry.content().strip();
            if (text.length() + line.length() > MAX_CHARS) {
                break;
            }
            text.append(line);
            count++;
        }
        return count == 0 ? new Profile("", 0) : new Profile(text.toString(), count);
    }

    /** 按与问题的字面相关度排序，同分时最近确认的在前。 */
    private static List<MemoryEntry> rank(String question, List<MemoryEntry> confirmed) {
        Set<String> questionPairs = bigrams(question);
        List<Scored> scored = new ArrayList<>(confirmed.size());
        for (MemoryEntry entry : confirmed) {
            scored.add(new Scored(entry, overlap(questionPairs, entry.content())));
        }
        scored.sort(
                Comparator.comparingInt(Scored::score)
                        .reversed()
                        .thenComparing(
                                scoredEntry -> confirmedAtOrEpoch(scoredEntry.entry()),
                                Comparator.reverseOrder()));
        return scored.stream().map(Scored::entry).toList();
    }

    private static Instant confirmedAtOrEpoch(MemoryEntry entry) {
        return entry.confirmedAt() == null ? Instant.EPOCH : entry.confirmedAt();
    }

    /** 问题里有几个二字片段出现在记忆正文里。 */
    private static int overlap(Set<String> questionPairs, String content) {
        if (questionPairs.isEmpty() || content == null || content.isBlank()) {
            return 0;
        }
        String normalized = normalize(content);
        int score = 0;
        for (String pair : questionPairs) {
            if (normalized.contains(pair)) {
                score++;
            }
        }
        return score;
    }

    /** 提取去重后的二字片段；中文按两字滑窗，英文按小写字母。 */
    private static Set<String> bigrams(String text) {
        Set<String> pairs = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return pairs;
        }
        String normalized = normalize(text);
        for (int index = 0; index + 2 <= normalized.length(); index++) {
            pairs.add(normalized.substring(index, index + 2));
        }
        return pairs;
    }

    private static String normalize(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (Character.isLetterOrDigit(character)) {
                builder.append(Character.toLowerCase(character));
            }
        }
        return builder.toString().toLowerCase(Locale.ROOT);
    }

    private static String label(MemoryKind kind) {
        return switch (kind) {
            case PREFERENCE -> "偏好";
            case FACT -> "事实";
            case PROFILE -> "画像";
        };
    }

    private record Scored(MemoryEntry entry, int score) {}
}
