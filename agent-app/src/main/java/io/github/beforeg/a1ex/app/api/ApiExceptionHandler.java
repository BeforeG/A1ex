package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.auth.AuthException;
import io.github.beforeg.a1ex.app.auth.ForbiddenException;
import io.github.beforeg.a1ex.app.auth.RateLimitException;
import io.github.beforeg.a1ex.infra.config.DataDirectoryException;
import io.github.beforeg.a1ex.infra.knowledge.KnowledgeException;
import java.io.UncheckedIOException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 把可预期的失败翻译成 400/401/429 + 中文说明，界面直接展示 {@code message}。 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler({
        IllegalArgumentException.class,
        DataDirectoryException.class,
        KnowledgeException.class,
        UncheckedIOException.class
    })
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> badRequest(RuntimeException e) {
        log.warn("请求被拒绝：{}", e.getMessage());
        return Map.of("message", e.getMessage() == null ? "请求无效" : e.getMessage());
    }

    /** 未登录、会话失效、账号密码错误。 */
    @ExceptionHandler(AuthException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Map<String, String> unauthorized(AuthException e) {
        return Map.of("message", e.getMessage() == null ? "请先登录" : e.getMessage());
    }

    /** 登录失败太多或注册太频繁。 */
    @ExceptionHandler(RateLimitException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public Map<String, String> tooManyRequests(RateLimitException e) {
        return Map.of("message", e.getMessage() == null ? "请求太频繁" : e.getMessage());
    }

    /** 普通用户访问管理员接口。 */
    @ExceptionHandler(ForbiddenException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Map<String, String> forbidden(ForbiddenException e) {
        return Map.of("message", e.getMessage() == null ? "没有权限" : e.getMessage());
    }
}
