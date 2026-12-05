package io.github.beforeg.a1ex.app.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录/注册的内存限流，防暴力破解和批量注册。
 *
 * <p>单进程部署足够；如果以后多实例，需要换成数据库或 Redis。窗口按「第一次失败的时间」算，窗口过后自动清零。
 */
public final class AuthRateLimiter {

    /** 同一账号 5 分钟内最多失败 5 次。 */
    static final int MAX_LOGIN_FAILURES = 5;

    static final Duration LOGIN_WINDOW = Duration.ofMinutes(5);

    /** 同一 IP 每小时最多注册 10 次。 */
    static final int MAX_REGISTRATIONS = 10;

    static final Duration REGISTER_WINDOW = Duration.ofHours(1);

    private final Map<String, Counter> loginFailures = new ConcurrentHashMap<>();
    private final Map<String, Counter> registrations = new ConcurrentHashMap<>();

    /** 这个账号是否已经被锁定。 */
    public boolean loginBlocked(String key) {
        Counter counter = loginFailures.get(key);
        if (counter == null) {
            return false;
        }
        if (counter.windowExpired(LOGIN_WINDOW)) {
            loginFailures.remove(key, counter);
            return false;
        }
        return counter.count >= MAX_LOGIN_FAILURES;
    }

    /** 记一次登录失败。 */
    public void recordLoginFailure(String key) {
        loginFailures.compute(
                key,
                (ignored, counter) ->
                        counter == null || counter.windowExpired(LOGIN_WINDOW)
                                ? new Counter(1, Instant.now())
                                : counter.incremented());
    }

    /** 登录成功后清掉失败记录。 */
    public void resetLogin(String key) {
        loginFailures.remove(key);
    }

    /** 这个 IP 是否注册太频繁。 */
    public boolean registrationBlocked(String ip) {
        Counter counter = registrations.get(ip);
        if (counter == null) {
            return false;
        }
        if (counter.windowExpired(REGISTER_WINDOW)) {
            registrations.remove(ip, counter);
            return false;
        }
        return counter.count >= MAX_REGISTRATIONS;
    }

    /** 记一次注册。 */
    public void recordRegistration(String ip) {
        registrations.compute(
                ip,
                (ignored, counter) ->
                        counter == null || counter.windowExpired(REGISTER_WINDOW)
                                ? new Counter(1, Instant.now())
                                : counter.incremented());
    }

    private record Counter(int count, Instant windowStart) {

        boolean windowExpired(Duration window) {
            return windowStart.plus(window).isBefore(Instant.now());
        }

        Counter incremented() {
            return new Counter(count + 1, windowStart);
        }
    }
}
