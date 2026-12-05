package io.github.beforeg.a1ex.app.auth;

/** 权限不够（需要管理员），接口层映射为 403。 */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
