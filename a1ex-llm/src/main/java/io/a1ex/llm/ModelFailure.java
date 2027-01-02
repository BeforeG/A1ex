package io.a1ex.llm;

import dev.langchain4j.exception.HttpException;
import io.a1ex.common.error.A1exException;
import io.a1ex.common.error.ErrorCode;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import java.util.concurrent.*;

/** Only fixed public messages cross the provider boundary. No response body or cause is retained. */
public final class ModelFailure extends A1exException {
    private final Integer httpStatus;
    private final boolean retryable;

    private ModelFailure(String message, Integer httpStatus, boolean retryable) {
        super(ErrorCode.EXTERNAL_SERVICE_ERROR, message);
        this.httpStatus = httpStatus;
        this.retryable = retryable;
    }

    public Integer httpStatus() { return httpStatus; }
    public boolean retryable() { return retryable; }

    static ModelFailure missingKey() {
        return new ModelFailure("请先在设置中填写模型服务的 API 密钥。", null, false);
    }

    public static ModelFailure classify(Throwable failure) {
        for (Throwable e = failure; e != null; e = e.getCause()) {
            if (e instanceof ModelFailure known) return known;
            if (e instanceof HttpException http) return http(http);
            if (e instanceof TimeoutException || e instanceof HttpTimeoutException || e instanceof SocketTimeoutException) {
                return new ModelFailure("模型响应超时，请稍后重试。", null, true);
            }
        }
        return new ModelFailure("无法连接模型服务或读取响应，请检查服务地址和网络。", null, true);
    }

    private static ModelFailure http(HttpException e) {
        int status = e.statusCode();
        String hint = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if (status == 402 || hint.contains("insufficient_quota") || hint.contains("insufficient balance")) {
            return new ModelFailure("模型服务额度不足，请检查余额。", status, false);
        }
        String message = switch (status) {
            case 401 -> "模型密钥无效或已过期，请检查提供商设置。";
            case 403 -> "模型服务拒绝访问，请检查账户权限。";
            case 404 -> "未找到模型或接口，请检查模型名称和服务地址。";
            case 408, 504 -> "模型响应超时，请稍后重试。";
            case 429 -> "模型请求过于频繁，请稍后重试。";
            case 400, 422 -> {
                if (hint.contains("reasoning") || hint.contains("thinking") || hint.contains("tool")) {
                    yield "模型拒绝了思考或工具调用参数，请切换模型或调整思考与工具设置。";
                }
                if (hint.contains("context_length") || hint.contains("context length")) yield "上下文过长，请压缩会话后重试。";
                yield "模型请求参数不合法，请检查模型与接口设置。";
            }
            default -> "模型服务返回异常，请检查服务状态。";
        };
        return new ModelFailure(message, status, status == 408 || status == 429 || status >= 500);
    }
}
