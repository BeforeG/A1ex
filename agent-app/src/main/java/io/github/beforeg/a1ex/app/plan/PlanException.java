package io.github.beforeg.a1ex.app.plan;

/** 模型没能给出有效计划（已重试一次）时抛出，消息可以直接给用户看。 */
public class PlanException extends RuntimeException {

    public PlanException(String message) {
        super(message);
    }
}
