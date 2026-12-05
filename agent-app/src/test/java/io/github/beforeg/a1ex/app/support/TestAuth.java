package io.github.beforeg.a1ex.app.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * 测试登录辅助。
 *
 * <p>多用户改造后不再有启动令牌，测试统一走真实注册/登录接口。为了兼容旧测试「直接构造仓储写数据」的写法，
 * 每个测试上下文固定使用第一个账号（管理员，使用中心库）：第一次调用注册，之后登录同一个账号。
 */
public final class TestAuth {

    private static final String USERNAME = "tester";

    private static final String PASSWORD = "test-password-123";

    private TestAuth() {}

    /**
     * 注册（或登录）固定测试账号，返回可直接放进 Cookie 头的会话。
     *
     * @param client HttpClient（测试里已有）
     * @param baseUrl 例如 http://127.0.0.1:12345
     * @return {@code a1ex_session=...}
     */
    public static String registerAndLogin(HttpClient client, String baseUrl) throws Exception {
        HttpResponse<String> login =
                post(
                        client,
                        baseUrl + "/api/auth/login",
                        "{\"username\":\"" + USERNAME + "\",\"password\":\"" + PASSWORD + "\"}");
        if (login.statusCode() == 200) {
            return cookieOf(login);
        }
        HttpResponse<String> register =
                post(
                        client,
                        baseUrl + "/api/auth/register",
                        "{\"username\":\""
                                + USERNAME
                                + "\",\"password\":\""
                                + PASSWORD
                                + "\",\"displayName\":\"测试用户\"}");
        if (register.statusCode() != 200) {
            throw new IllegalStateException(
                    "测试账号注册失败：" + register.statusCode() + " " + register.body());
        }
        return cookieOf(register);
    }

    private static HttpResponse<String> post(HttpClient client, String url, String body)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(url))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String cookieOf(HttpResponse<String> response) {
        return response.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("a1ex_session="))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("响应里没有会话 Cookie"))
                .split(";", 2)[0];
    }
}
