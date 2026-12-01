package io.github.beforeg.a1ex.infra.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 逐行差异：确认弹窗里「改了什么」的依据。 */
@DisplayName("逐行差异")
class LineDiffTest {

    @Test
    @DisplayName("新增、删除与未变行分别用 +/-/空格 前缀")
    void showsDiff() {
        String diff = LineDiff.unified(List.of("a", "b", "c"), List.of("a", "B", "c"));

        assertThat(diff.lines().toList()).containsExactly(" a", "-b", "+B", " c");
    }

    @Test
    @DisplayName("纯新增内容全部带 +")
    void addedLines() {
        assertThat(LineDiff.added(List.of("第一行", "第二行"))).isEqualTo("+第一行\n+第二行");
    }

    @Test
    @DisplayName("文件太大时退化为摘要对比")
    void fallsBackForHugeFiles() {
        List<String> before = new ArrayList<>();
        List<String> after = new ArrayList<>();
        for (int i = 0; i < 1200; i++) {
            before.add("old " + i);
            after.add("new " + i);
        }

        assertThat(LineDiff.unified(before, after)).contains("文件较大");
    }

    @Test
    @DisplayName("差异过长时截断并说明总数")
    void truncatesLongDiff() {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 250; i++) {
            lines.add("line " + i);
        }

        String diff = LineDiff.added(lines);

        assertThat(diff).contains("差异过长").contains("共 250 行");
    }
}
