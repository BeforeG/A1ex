package io.github.beforeg.a1ex.infra.model;

/**
 * 连接测试结果。
 *
 * @param status 分类
 * @param message 给人看的说明
 * @param httpStatus 服务端状态码，网络错误时为 {@code null}
 */
public record ConnectionTestResult(ConnectionStatus status, String message, Integer httpStatus) {}
