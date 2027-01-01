package io.a1ex.common.error;

public final class ExternalServiceException extends A1exException {
    public ExternalServiceException(String message) {
        super(ErrorCode.EXTERNAL_SERVICE_ERROR, message);
    }
}
