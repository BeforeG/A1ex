package io.a1ex.common.error;

public final class ResourceNotFoundException extends A1exException {
    public ResourceNotFoundException(String message) {
        super(ErrorCode.NOT_FOUND, message);
    }
}
