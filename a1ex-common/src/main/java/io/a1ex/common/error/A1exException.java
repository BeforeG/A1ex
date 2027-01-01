package io.a1ex.common.error;

public class A1exException extends RuntimeException {
    private final ErrorCode code;

    public A1exException(ErrorCode code, String message) {
        this(code, message, null);
    }

    public A1exException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
