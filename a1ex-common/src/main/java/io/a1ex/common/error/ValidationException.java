package io.a1ex.common.error;

public final class ValidationException extends A1exException {
    public ValidationException(String message) {
        super(ErrorCode.VALIDATION_ERROR, message);
    }
}
