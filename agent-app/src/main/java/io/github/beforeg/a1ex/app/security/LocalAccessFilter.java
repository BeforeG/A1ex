package io.github.beforeg.a1ex.app.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 本地访问守卫：只接受来自本机地址、Host/Origin 合法的请求，并要求已用启动令牌换过会话。
 *
 * <p>不用 Spring Security：规则很少，写清楚比配一大堆默认值更好维护。三类拒绝：
 *
 * <ul>
 *   <li>Host 不是 127.0.0.1 / localhost / [::1]：403（防 DNS rebinding）
 *   <li>Origin 存在但不是本机来源：403（防跨站请求）
 *   <li>没有有效会话 Cookie：401（挡掉同机其他程序与本机浏览器里的其他网页）
 * </ul>
 *
 * <p>放行的只有：{@code /auth}（换令牌）、{@code /api/health}（只返回应用名与版本）、静态资源。
 */
public class LocalAccessFilter extends OncePerRequestFilter {

    private final LocalAccessGuard guard;
    private final Set<String> extraOrigins;

    /**
     * @param guard 令牌管理
     * @param extraOrigins 额外允许的 Origin（开发模式下 Vite 服务器用），已经是小写形式
     */
    public LocalAccessFilter(LocalAccessGuard guard, Set<String> extraOrigins) {
        this.guard = guard;
        this.extraOrigins = Set.copyOf(extraOrigins);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int port = request.getLocalPort();

        if (!isHostAllowed(request.getHeader("Host"), port)) {
            reject(response, 403, "Host 不被允许：只接受本机地址访问。");
            return;
        }
        if (!isOriginAllowed(request.getHeader("Origin"), port, extraOrigins)) {
            reject(response, 403, "Origin 不被允许：只接受本机页面发起的请求。");
            return;
        }

        addSecurityHeaders(response);

        if (isPublicPath(request.getRequestURI()) || hasValidSession(request)) {
            chain.doFilter(request, response);
            return;
        }
        reject(response, 401, "需要访问令牌：请用启动应用时打开的链接进入。");
    }

    /** 校验 Host，允许带或不带端口。 */
    static boolean isHostAllowed(String hostHeader, int port) {
        if (hostHeader == null || hostHeader.isBlank()) {
            return false;
        }
        String host = hostHeader.trim().toLowerCase(Locale.ROOT);
        return allowedHosts(port).contains(host) || allowedHosts(80).contains(host);
    }

    /** 校验 Origin；没有 Origin 头（同源导航、命令行工具）视为通过。 */
    static boolean isOriginAllowed(String originHeader, int port, Set<String> extraOrigins) {
        if (originHeader == null || originHeader.isBlank()) {
            return true;
        }
        String origin = originHeader.trim().toLowerCase(Locale.ROOT);
        return allowedOrigins(port).contains(origin)
                || allowedOrigins(80).contains(origin)
                || extraOrigins.contains(origin);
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

    /** 不需要会话就能访问的路径。 */
    static boolean isPublicPath(String path) {
        if (path == null) {
            return false;
        }
        return path.equals("/auth")
                || path.equals("/api/health")
                || path.equals("/favicon.ico")
                || path.startsWith("/assets/");
    }

    private boolean hasValidSession(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        for (Cookie cookie : cookies) {
            if (LocalAccessGuard.SESSION_COOKIE.equals(cookie.getName())
                    && guard.isSessionValid(cookie.getValue())) {
                return true;
            }
        }
        return false;
    }

    private static void addSecurityHeaders(HttpServletResponse response) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    private static void reject(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("text/plain; charset=UTF-8");
        response.getWriter().write(message);
    }
}
