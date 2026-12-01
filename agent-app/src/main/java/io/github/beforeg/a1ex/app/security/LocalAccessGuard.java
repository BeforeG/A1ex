package io.github.beforeg.a1ex.app.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 本地访问的令牌管理。
 *
 * <p>启动时生成一次性的「启动令牌」，打印/打开给用户；浏览器带着它访问 {@code /auth} 换取会话令牌，会话令牌放在 HttpOnly Cookie
 * 里。启动令牌不出现在后续请求中，避免留在地址栏和浏览器历史里。
 *
 * <p>单用户本地应用，同一时刻只保留一个会话；重新打开启动链接会换掉旧会话。
 */
public final class LocalAccessGuard {

    /** 会话 Cookie 的名字。 */
    public static final String SESSION_COOKIE = "a1ex_session";

    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String launchToken;
    private final AtomicReference<String> sessionToken = new AtomicReference<>();

    public LocalAccessGuard() {
        this(randomToken());
    }

    /** 指定启动令牌，主要用于测试。 */
    public LocalAccessGuard(String launchToken) {
        this.launchToken = Objects.requireNonNull(launchToken, "launchToken");
    }

    /** 启动令牌，只用于拼接给用户打开的链接。 */
    public String launchToken() {
        return launchToken;
    }

    /** 判断候选值是否是启动令牌（常量时间比较，避免时序侧信道）。 */
    public boolean matchesLaunchToken(String candidate) {
        return constantTimeEquals(launchToken, candidate);
    }

    /**
     * 用启动令牌换一个新的会话令牌。
     *
     * @return 会话令牌，写进 HttpOnly Cookie
     */
    public String startSession() {
        String session = randomToken();
        sessionToken.set(session);
        return session;
    }

    /** 判断会话 Cookie 的值是否有效。 */
    public boolean isSessionValid(String candidate) {
        String current = sessionToken.get();
        return current != null && constantTimeEquals(current, candidate);
    }

    private static boolean constantTimeEquals(String expected, String candidate) {
        if (candidate == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                candidate.getBytes(StandardCharsets.UTF_8));
    }

    private static String randomToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
