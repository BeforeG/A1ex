package io.github.beforeg.a1ex.app.security;

import io.github.beforeg.a1ex.app.auth.CurrentUser;
import io.github.beforeg.a1ex.infra.auth.AppUser;
import io.github.beforeg.a1ex.infra.auth.SessionTokens;
import io.github.beforeg.a1ex.infra.auth.UserRepository;
import io.github.beforeg.a1ex.infra.auth.UserSessionRepository;
import io.github.beforeg.a1ex.infra.db.UserContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 会话认证 + 跨站防护。
 *
 * <p>三类拒绝：
 *
 * <ul>
 *   <li>Host 不在允许列表：403（防 DNS rebinding）
 *   <li>Origin 不是同源、也不在白名单：403（防跨站请求）
 *   <li>没有有效会话 Cookie：对 {@code /api} 返回 401
 * </ul>
 *
 * <p>放行的：{@code /api/health}、登录/注册/登出、静态页面与资源（SPA 自己会跳到登录页）。 公网部署时再靠反向代理做 HTTPS、限流和访问控制。
 */
public class SessionAuthFilter extends OncePerRequestFilter {

    /** 会话 Cookie 名。 */
    public static final String SESSION_COOKIE = "a1ex_session";

    private final UserRepository users;
    private final UserSessionRepository sessions;
    private final Set<String> extraHosts;
    private final Set<String> extraOrigins;
    private final Duration sessionTtl;
    private final boolean hstsEnabled;

    public SessionAuthFilter(
            UserRepository users,
            UserSessionRepository sessions,
            Set<String> extraHosts,
            Set<String> extraOrigins,
            Duration sessionTtl,
            boolean hstsEnabled) {
        this.users = users;
        this.sessions = sessions;
        this.extraHosts = Set.copyOf(extraHosts);
        this.extraOrigins = Set.copyOf(extraOrigins);
        this.sessionTtl = sessionTtl;
        this.hstsEnabled = hstsEnabled;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int port = request.getLocalPort();
        String hostHeader = request.getHeader("Host");
        if (!isHostAllowed(hostHeader, port, extraHosts)) {
            reject(response, 403, "Host 不被允许");
            return;
        }
        if (!isOriginAllowed(request, port, extraOrigins)) {
            reject(response, 403, "Origin 不被允许");
            return;
        }
        addSecurityHeaders(request, response);

        if (isPublicPath(request.getRequestURI())) {
            chain.doFilter(request, response);
            return;
        }
        Optional<CurrentUser> user = resolveSession(request);
        if (user.isEmpty()) {
            if (request.getRequestURI().startsWith("/api")) {
                reject(response, 401, "请先登录");
            } else {
                // 静态资源放行，SPA 前端会跳到登录页
                chain.doFilter(request, response);
            }
            return;
        }
        request.setAttribute(CurrentUser.ATTRIBUTE, user.get());
        UserContext.set(user.get().id());
        try {
            chain.doFilter(request, response);
        } finally {
            UserContext.clear();
        }
    }

    /** 校验 Host：默认允许本机，配置项可加公网域名/IP。 */
    static boolean isHostAllowed(String hostHeader, int port, Set<String> extraHosts) {
        if (hostHeader == null || hostHeader.isBlank()) {
            return false;
        }
        String host = hostHeader.trim().toLowerCase(Locale.ROOT);
        String hostOnly = stripPort(host);
        return allowedHosts(port).contains(host)
                || allowedHosts(80).contains(host)
                || extraHosts.contains(host)
                || extraHosts.contains(hostOnly)
                || extraHosts.stream()
                        .anyMatch(configured -> (configured + ":" + port).equals(host));
    }

    /** 去掉 Host 里的端口（IPv6 的 [::1]:8080 也能处理）。 */
    private static String stripPort(String host) {
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            return end > 0 ? host.substring(0, end + 1) : host;
        }
        int colon = host.lastIndexOf(':');
        return colon > 0 ? host.substring(0, colon) : host;
    }

    /** 校验 Origin：同源、本机来源或配置白名单；没有 Origin（命令行/同源导航）视为通过。 */
    boolean isOriginAllowed(HttpServletRequest request, int port, Set<String> extraOrigins) {
        String originHeader = request.getHeader("Origin");
        if (originHeader == null || originHeader.isBlank()) {
            return true;
        }
        String origin = originHeader.trim().toLowerCase(Locale.ROOT);
        if (allowedOrigins(port).contains(origin) || extraOrigins.contains(origin)) {
            return true;
        }
        // 同源：Origin 的主机与请求 Host 一致（兼容 ECS 域名 + 反向代理）
        try {
            URI uri = URI.create(origin);
            String hostHeader = request.getHeader("Host");
            if (hostHeader == null || hostHeader.isBlank() || uri.getHost() == null) {
                return false;
            }
            String requestHost = hostHeader.trim().toLowerCase(Locale.ROOT);
            int colon = requestHost.lastIndexOf(':');
            String hostOnly =
                    colon > 0 && requestHost.indexOf(']') < colon
                            ? requestHost.substring(0, colon)
                            : requestHost;
            return uri.getHost().equalsIgnoreCase(hostOnly);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static Set<String> allowedHosts(int port) {
        return Stream.of("127.0.0.1", "localhost", "[::1]")
                .flatMap(host -> Stream.of(host, host + ":" + port))
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Set<String> allowedOrigins(int port) {
        return Stream.of("127.0.0.1", "localhost", "[::1]")
                .map(host -> "http://" + host + ":" + port)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** 不需要登录就能访问的路径。 */
    static boolean isPublicPath(String path) {
        if (path == null) {
            return false;
        }
        return path.equals("/api/health")
                || path.equals("/api/auth/login")
                || path.equals("/api/auth/register")
                || path.equals("/api/auth/logout")
                || path.equals("/favicon.ico")
                || !path.startsWith("/api");
    }

    /** 从 Cookie 解析会话，并顺带做滑动续期。 */
    private Optional<CurrentUser> resolveSession(HttpServletRequest request) {
        String token = readCookie(request, SESSION_COOKIE);
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        Optional<UserSessionRepository.StoredSession> session =
                sessions.findValid(SessionTokens.hash(token), now);
        if (session.isEmpty()) {
            return Optional.empty();
        }
        Optional<AppUser> user = users.findById(session.get().userId());
        if (user.isEmpty() || !user.get().enabled()) {
            return Optional.empty();
        }
        if (session.get().expiresAt().minus(sessionTtl.dividedBy(2)).isBefore(now)) {
            sessions.touch(session.get().id(), now.plus(sessionTtl));
        }
        return Optional.of(CurrentUser.of(user.get()));
    }

    private static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /** 基础安全头；HTTPS 部署（反向代理之后）时追加 HSTS。 */
    private void addSecurityHeaders(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader(
                "Content-Security-Policy",
                "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline';"
                        + " script-src 'self'; connect-src 'self'; frame-ancestors 'none'");
        response.setHeader(
                "Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");
        if (hstsEnabled || isSecureRequest(request)) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        }
    }

    private static boolean isSecureRequest(HttpServletRequest request) {
        if (request.isSecure()) {
            return true;
        }
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        return forwardedProto != null && "https".equalsIgnoreCase(forwardedProto.trim());
    }

    private static void reject(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json; charset=UTF-8");
        response.getWriter().write("{\"message\":\"" + message + "\"}");
    }
}
