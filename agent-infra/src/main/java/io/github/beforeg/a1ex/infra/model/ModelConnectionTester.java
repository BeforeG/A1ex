package io.github.beforeg.a1ex.infra.model;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Objects;
import javax.net.ssl.SSLException;

/**
 * 测试模型接口是否可用，并区分「Key 不对」与「网络不通」。
 *
 * <p>用 OpenAI 兼容接口的 {@code GET <baseUrl>/models}：这个请求便宜、不需要消耗 token，而且各家都实现。401/403 说明 Key
 * 有问题，DNS/连接/超时说明网络有问题，两者对用户意味着完全不同的操作。
 */
public final class ModelConnectionTester {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient client;

    public ModelConnectionTester() {
        this(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
    }

    ModelConnectionTester(HttpClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    /**
     * 测试连接。
     *
     * @param baseUrl 接口地址，例如 {@code https://api.deepseek.com}
     * @param apiKey 模型 Key，为空时直接返回 {@link ConnectionStatus#MISSING_KEY}
     * @return 分类后的结果
     */
    public ConnectionTestResult test(String baseUrl, String apiKey) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return new ConnectionTestResult(ConnectionStatus.NETWORK, "接口地址为空", null);
        }
        if (apiKey == null || apiKey.isBlank()) {
            return new ConnectionTestResult(ConnectionStatus.MISSING_KEY, "请先填写并保存 API Key", null);
        }

        URI uri;
        try {
            uri = URI.create(stripTrailingSlash(baseUrl.trim()) + "/models");
        } catch (IllegalArgumentException e) {
            return new ConnectionTestResult(
                    ConnectionStatus.NETWORK, "接口地址不是合法 URL：" + baseUrl, null);
        }

        HttpRequest request =
                HttpRequest.newBuilder(uri)
                        .timeout(REQUEST_TIMEOUT)
                        .header("Authorization", "Bearer " + apiKey.trim())
                        .header("Accept", "application/json")
                        .GET()
                        .build();

        HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            return new ConnectionTestResult(ConnectionStatus.NETWORK, "连接超时，请检查网络或代理", null);
        } catch (ConnectException e) {
            return new ConnectionTestResult(ConnectionStatus.NETWORK, "无法连接到服务器，请检查网络", null);
        } catch (UnknownHostException e) {
            return new ConnectionTestResult(ConnectionStatus.NETWORK, "域名解析失败，请检查接口地址与网络", null);
        } catch (SSLException e) {
            return new ConnectionTestResult(
                    ConnectionStatus.NETWORK, "HTTPS 握手失败，请检查证书或代理设置", null);
        } catch (IOException e) {
            return new ConnectionTestResult(
                    ConnectionStatus.NETWORK, "网络错误：" + e.getMessage(), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ConnectionTestResult(ConnectionStatus.NETWORK, "测试被中断", null);
        }

        int status = response.statusCode();
        return switch (status) {
            case 200, 201, 204 -> new ConnectionTestResult(ConnectionStatus.OK, "连接成功", status);
            case 401, 403 ->
                    new ConnectionTestResult(
                            ConnectionStatus.INVALID_KEY,
                            "API Key 无效或没有权限（HTTP " + status + "）",
                            status);
            default ->
                    new ConnectionTestResult(
                            ConnectionStatus.SERVER,
                            "服务端返回 HTTP " + status + "：" + brief(response.body()),
                            status);
        };
    }

    private static String stripTrailingSlash(String baseUrl) {
        String value = baseUrl;
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static String brief(String body) {
        if (body == null || body.isBlank()) {
            return "（无响应内容）";
        }
        String trimmed = body.strip();
        return trimmed.length() <= 200 ? trimmed : trimmed.substring(0, 200) + "…";
    }
}
