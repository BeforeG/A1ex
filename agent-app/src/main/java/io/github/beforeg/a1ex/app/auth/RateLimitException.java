package io.github.beforeg.a1ex.app.auth;

/** 触发限流（登录失败太多 / 注册太频繁），接口层映射为 429。 */
public class RateLimitException extends RuntimeException {

    public RateLimitException(String message) {
        super(message);
    }
}
