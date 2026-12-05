package io.github.beforeg.a1ex.infra.schedule;

/** 定时任务读写失败时抛出，消息可以直接给界面看。 */
public class ScheduleException extends RuntimeException {

    public ScheduleException(String message, Throwable cause) {
        super(message, cause);
    }
}
