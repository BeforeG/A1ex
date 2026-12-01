package io.github.beforeg.a1ex.app.api;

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

/** 把可预期的失败翻译成 400 + 中文说明，界面直接展示 {@code message}。 */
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
}
