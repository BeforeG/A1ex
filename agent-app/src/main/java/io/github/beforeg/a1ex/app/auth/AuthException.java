package io.github.beforeg.a1ex.app.auth;

/** 认证失败（账号或密码不对、会话失效、账号停用），接口层映射为 401。 */
public class AuthException extends RuntimeException {

    public AuthException(String message) {
        super(message);
    }
}
