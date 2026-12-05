package io.github.beforeg.a1ex.app.plan;

import java.util.List;

/**
 * 一份待确认的结构化计划。
 *
 * @param goal 计划目标（一句话）
 * @param steps 按顺序执行的步骤，每条一句话
 */
public record Plan(String goal, List<String> steps) {

    /** 一份计划最多几步。 */
    public static final int MAX_STEPS = 8;

    /** 摘要，给日志和界面标题用。 */
    public String summary() {
        return "目标：" + goal + "（" + steps.size() + " 步）";
    }
}
