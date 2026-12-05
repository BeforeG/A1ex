package io.github.beforeg.a1ex.app.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 测试登录辅助：注册一个唯一账号并返回会话 Cookie。
 *
 * <p>多用户改造后不再有启动令牌，测试统一走真实的注册接口；每个测试用唯一用户名，互不影响。
 */
public final class TestAuth {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private static final String PASSWORD = "test-password-123";

    private TestAuth() {}

    /**
     * 注册并登录，返回可直接放进 Cookie 头的字符串。
     *
     * @param client HttpClient（测试里已有）
     * @param baseUrl 例如 http://127.0.0.1:12345
     * @return {@code a1ex_session=...}
     */
    public static String registerAndLogin(HttpClient client, String baseUrl) throws Exception {
        String username = "tester" + SEQUENCE.getAndIncrement();
        String body =
                "{\"username\":\""
                        + username
                        + "\",\"password\":\""
                        + PASSWORD
                        + "\",\"displayName\":\"测试用户\"}";
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(URI.create(baseUrl + "/api/auth/register"))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(body))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "测试账号注册失败：" + response.statusCode() + " " + response.body());
        }
        return response.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("a1ex_session="))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("注册成功但没有会话 Cookie"))
                .split(";", 2)[0];
    }
}
