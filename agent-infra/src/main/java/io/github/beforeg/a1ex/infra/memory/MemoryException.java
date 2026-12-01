package io.github.beforeg.a1ex.infra.memory;

/** 记忆读写失败时抛出，消息可以直接给界面看。 */
public class MemoryException extends RuntimeException {

    public MemoryException(String message) {
        super(message);
    }

    public MemoryException(String message, Throwable cause) {
        super(message, cause);
    }
}
