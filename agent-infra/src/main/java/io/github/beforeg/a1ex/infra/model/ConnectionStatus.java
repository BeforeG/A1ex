package io.github.beforeg.a1ex.infra.model;

/** 连接测试的结果分类，界面据此给出不同提示。 */
public enum ConnectionStatus {

    /** 能连上、Key 有效。 */
    OK("连接成功"),

    /** 没有配置 Key。 */
    MISSING_KEY("还没有填写 API Key"),

    /** Key 无效或没有权限（HTTP 401/403）。 */
    INVALID_KEY("API Key 无效或没有权限"),

    /** 网络问题：DNS、拒绝连接、超时、证书错误。 */
    NETWORK("网络不通或超时"),

    /** 服务端返回了其他错误状态码。 */
    SERVER("服务端返回错误");

    private final String description;

    ConnectionStatus(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
