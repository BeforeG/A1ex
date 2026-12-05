package io.github.beforeg.a1ex.infra.notification;

/** 通知读写失败时抛出。 */
public class NotificationException extends RuntimeException {

    public NotificationException(String message, Throwable cause) {
        super(message, cause);
    }
}
