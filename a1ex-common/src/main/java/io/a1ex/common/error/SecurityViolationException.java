package io.a1ex.common.error;

public final class SecurityViolationException extends A1exException {
    public SecurityViolationException(String message) {
        super(ErrorCode.SECURITY_VIOLATION, message);
    }
}
