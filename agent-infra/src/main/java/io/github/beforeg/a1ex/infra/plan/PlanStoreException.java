package io.github.beforeg.a1ex.infra.plan;

/** 计划读写失败时抛出，消息可以直接给界面看。 */
public class PlanStoreException extends RuntimeException {

    public PlanStoreException(String message, Throwable cause) {
        super(message, cause);
    }

    public PlanStoreException(String message) {
        super(message);
    }
}
