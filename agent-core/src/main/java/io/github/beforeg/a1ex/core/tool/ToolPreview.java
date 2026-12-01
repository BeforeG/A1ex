package io.github.beforeg.a1ex.core.tool;

import java.util.Optional;

/**
 * 工具执行前的预览，用于确认弹窗告诉用户「要改什么、改哪个文件」。
 *
 * @param summary 一句话说明（例如「覆盖文件 a.txt：12 B → 34 B（+3 -1 行）」）
 * @param target 目标（通常是文件路径），没有就为 {@code null}
 * @param detail 逐行差异或详细说明，没有就为 {@code null}
 */
public record ToolPreview(String summary, String target, String detail) {

    public ToolPreview {
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("预览说明不能为空");
        }
    }

    /** 没有可预览的内容。 */
    public static Optional<ToolPreview> none() {
        return Optional.empty();
    }
}
