package io.github.beforeg.a1ex.infra.workspace;

import java.util.ArrayList;
import java.util.List;

/**
 * 逐行差异（unified diff 风格），用于写文件前的确认弹窗。
 *
 * <p>用最朴素的 LCS 动态规划：个人文档规模够用。行数太多时（两边的乘积超过 100 万）退化成 「只给出新增/删除行数，不逐行对比」，避免占内存和卡住界面。输出最多 200
 * 行，超出会截断。
 */
public final class LineDiff {

    /** 超过这个规模就不做逐行对比。 */
    private static final long MAX_DP_CELLS = 1_000_000L;

    /** 差异文本最多输出多少行。 */
    private static final int MAX_DIFF_LINES = 200;

    private LineDiff() {}

    /** 逐行差异：前缀 {@code +} 是新增，{@code -} 是删除，空格是未变。 */
    public static String unified(List<String> before, List<String> after) {
        int oldCount = before.size();
        int newCount = after.size();
        if ((long) oldCount * newCount > MAX_DP_CELLS) {
            return "原文件 " + oldCount + " 行，新内容 " + newCount + " 行（文件较大，不逐行对比）";
        }
        int[][] lcs = new int[oldCount + 1][newCount + 1];
        for (int i = oldCount - 1; i >= 0; i--) {
            for (int j = newCount - 1; j >= 0; j--) {
                if (before.get(i).equals(after.get(j))) {
                    lcs[i][j] = lcs[i + 1][j + 1] + 1;
                } else {
                    lcs[i][j] = Math.max(lcs[i + 1][j], lcs[i][j + 1]);
                }
            }
        }
        List<String> lines = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < oldCount && j < newCount) {
            if (before.get(i).equals(after.get(j))) {
                lines.add(" " + before.get(i));
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                lines.add("-" + before.get(i));
                i++;
            } else {
                lines.add("+" + after.get(j));
                j++;
            }
        }
        while (i < oldCount) {
            lines.add("-" + before.get(i));
            i++;
        }
        while (j < newCount) {
            lines.add("+" + after.get(j));
            j++;
        }
        return render(lines);
    }

    /** 纯新增（追加写的预览）。 */
    public static String added(List<String> linesToAdd) {
        List<String> lines = new ArrayList<>();
        for (String line : linesToAdd) {
            lines.add("+" + line);
        }
        return render(lines);
    }

    private static String render(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        int shown = Math.min(lines.size(), MAX_DIFF_LINES);
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines.get(i));
        }
        if (lines.size() > shown) {
            builder.append("\n…（差异过长，只显示前 ")
                    .append(MAX_DIFF_LINES)
                    .append(" 行，共 ")
                    .append(lines.size())
                    .append(" 行）");
        }
        return builder.toString();
    }
}
