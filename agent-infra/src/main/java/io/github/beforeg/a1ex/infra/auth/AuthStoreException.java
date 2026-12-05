package io.github.beforeg.a1ex.infra.auth;

/** 账号或会话读写失败时抛出。 */
public class AuthStoreException extends RuntimeException {

    public AuthStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
