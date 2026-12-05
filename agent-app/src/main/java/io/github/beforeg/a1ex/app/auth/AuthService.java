package io.github.beforeg.a1ex.app.auth;

import io.github.beforeg.a1ex.infra.auth.AppUser;
import io.github.beforeg.a1ex.infra.auth.PasswordHasher;
import io.github.beforeg.a1ex.infra.auth.SessionTokens;
import io.github.beforeg.a1ex.infra.auth.UserRepository;
import io.github.beforeg.a1ex.infra.auth.UserRole;
import io.github.beforeg.a1ex.infra.auth.UserSessionRepository;
import io.github.beforeg.a1ex.infra.db.UserDatabaseRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 注册、登录、登出与会话。
 *
 * <p>规则：开放注册；**第一个注册的账号自动成为管理员**，之后注册的都是普通用户。密码用 PBKDF2 哈希后入库， 会话只存 token 摘要；登录失败按「账号 + IP」限流，注册按
 * IP 限流。
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** 登录名规则：小写字母/数字开头，可含 _ . -，总长 3～32。 */
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_.-]{2,31}$");

    /** 密码长度限制。 */
    private static final int MIN_PASSWORD = 8;

    private static final int MAX_PASSWORD = 128;

    private final UserRepository users;
    private final UserSessionRepository sessions;
    private final AuthRateLimiter limiter;
    private final UserDatabaseRegistry databases;
    private final Duration sessionTtl;

    /** 保证「第一个注册者」判断与创建是原子的。 */
    private final Object registrationLock = new Object();

    public AuthService(
            UserRepository users,
            UserSessionRepository sessions,
            AuthRateLimiter limiter,
            UserDatabaseRegistry databases,
            @Value("${a1ex.auth.session-days:7}") long sessionDays) {
        this.users = users;
        this.sessions = sessions;
        this.limiter = limiter;
        this.databases = databases;
        this.sessionTtl = Duration.ofDays(Math.max(1, sessionDays));
    }

    /**
     * 注册并自动登录。
     *
     * @param username 登录名
     * @param password 明文密码
     * @param displayName 显示名，可为 {@code null}
     * @param clientIp 客户端 IP（限流用），未知时为 {@code null}
     * @return 会话与账号
     */
    public Result register(String username, String password, String displayName, String clientIp) {
        String normalized = normalizeUsername(username);
        validatePassword(password);
        String ip = clientIp == null ? "unknown" : clientIp;
        if (limiter.registrationBlocked(ip)) {
            throw new RateLimitException("注册太频繁，请稍后再试");
        }
        String display = normalizeDisplayName(displayName);
        synchronized (registrationLock) {
            if (users.findByUsername(normalized).isPresent()) {
                throw new IllegalArgumentException("用户名已被占用");
            }
            UserRole role = users.count() == 0 ? UserRole.ADMIN : UserRole.USER;
            AppUser user = users.create(normalized, PasswordHasher.hash(password), display, role);
            if (role == UserRole.ADMIN) {
                // 第一个管理员沿用中心库，老数据不用迁移
                databases.assignLegacyAdmin(user.id());
            }
            limiter.recordRegistration(ip);
            log.info("新账号注册：{}（{}）", user.username(), user.role().code());
            return new Result(user, newSession(user), role == UserRole.ADMIN);
        }
    }

    /**
     * 登录。
     *
     * @param username 登录名
     * @param password 明文密码
     * @param clientIp 客户端 IP（限流用）
     * @return 会话与账号
     */
    public Result login(String username, String password, String clientIp) {
        String normalized = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        String key = normalized + "@" + (clientIp == null ? "unknown" : clientIp);
        if (limiter.loginBlocked(key)) {
            throw new RateLimitException("登录失败次数过多，请 5 分钟后再试");
        }
        Optional<AppUser> found = users.findByUsername(normalized);
        if (found.isEmpty() || !PasswordHasher.matches(password, found.get().passwordHash())) {
            limiter.recordLoginFailure(key);
            throw new AuthException("用户名或密码不正确");
        }
        AppUser user = found.get();
        if (!user.enabled()) {
            throw new AuthException("账号已被停用");
        }
        limiter.resetLogin(key);
        users.markLogin(user.id());
        return new Result(user, newSession(user), false);
    }

    /** 登出：删除服务端会话。重复登出无副作用。 */
    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            sessions.deleteByTokenHash(SessionTokens.hash(token));
        }
    }

    /**
     * 修改自己的密码；改完所有会话失效，需要重新登录。
     *
     * @param userId 当前账号 id
     * @param oldPassword 原密码
     * @param newPassword 新密码
     */
    public void changePassword(String userId, String oldPassword, String newPassword) {
        AppUser user = users.findById(userId).orElseThrow(() -> new AuthException("账号不存在，请重新登录"));
        if (!PasswordHasher.matches(oldPassword, user.passwordHash())) {
            throw new AuthException("原密码不正确");
        }
        validatePassword(newPassword);
        users.updatePassword(userId, PasswordHasher.hash(newPassword));
        sessions.deleteByUser(userId);
        log.info("账号 {} 修改了密码，已让所有会话失效", user.username());
    }

    /** 会话有效期。 */
    public Duration sessionTtl() {
        return sessionTtl;
    }

    /**
     * 生成会话 token 并入库。
     *
     * @param user 账号
     * @return Cookie 里要放的 token
     */
    private String newSession(AppUser user) {
        String token = SessionTokens.generate();
        sessions.deleteExpired(Instant.now());
        sessions.create(user.id(), SessionTokens.hash(token), Instant.now().plus(sessionTtl));
        return token;
    }

    private static String normalizeUsername(String username) {
        String normalized = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        if (!USERNAME_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("用户名需为 3～32 位小写字母、数字或 _ . -，且以字母或数字开头");
        }
        return normalized;
    }

    static void validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new IllegalArgumentException("密码至少 " + MIN_PASSWORD + " 位");
        }
        if (password.length() > MAX_PASSWORD) {
            throw new IllegalArgumentException("密码最多 " + MAX_PASSWORD + " 位");
        }
    }

    private static String normalizeDisplayName(String displayName) {
        if (displayName == null || displayName.isBlank()) {
            return null;
        }
        String trimmed = displayName.strip();
        if (trimmed.length() > 32) {
            throw new IllegalArgumentException("显示名最多 32 个字");
        }
        return trimmed;
    }

    /**
     * 注册/登录结果。
     *
     * @param user 账号
     * @param sessionToken Cookie 里要放的会话 token
     * @param firstAdmin 这次注册是否创建了第一个管理员
     */
    public record Result(AppUser user, String sessionToken, boolean firstAdmin) {}
}
