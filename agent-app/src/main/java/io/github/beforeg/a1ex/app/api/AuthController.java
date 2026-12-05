package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.auth.AuthService;
import io.github.beforeg.a1ex.app.auth.CurrentUser;
import io.github.beforeg.a1ex.app.security.ClientIpResolver;
import io.github.beforeg.a1ex.infra.auth.AppUser;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 注册、登录、登出、当前用户。公网部署时由反向代理负责 HTTPS，Cookie 安全属性按配置开启。 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /** 会话 Cookie 名。 */
    public static final String SESSION_COOKIE = "a1ex_session";

    private final AuthService auth;
    private final ClientIpResolver clientIpResolver;
    private final boolean cookieSecure;

    public AuthController(
            AuthService auth,
            ClientIpResolver clientIpResolver,
            @Value("${a1ex.security.cookie-secure:false}") boolean cookieSecure) {
        this.auth = auth;
        this.clientIpResolver = clientIpResolver;
        this.cookieSecure = cookieSecure;
    }

    /** 注册（第一个注册的账号是管理员）并自动登录。 */
    @PostMapping("/register")
    public AuthResponse register(
            @RequestBody RegisterRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse) {
        AuthService.Result result =
                auth.register(
                        request.username(),
                        request.password(),
                        request.displayName(),
                        clientIpResolver.resolve(servletRequest));
        setSessionCookie(servletResponse, result.sessionToken());
        return new AuthResponse(toView(result.user()), result.firstAdmin());
    }

    /** 登录。 */
    @PostMapping("/login")
    public AuthResponse login(
            @RequestBody LoginRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse) {
        AuthService.Result result =
                auth.login(
                        request.username(),
                        request.password(),
                        clientIpResolver.resolve(servletRequest));
        setSessionCookie(servletResponse, result.sessionToken());
        return new AuthResponse(toView(result.user()), false);
    }

    /** 登出：删除服务端会话并清 Cookie。重复登出无副作用。 */
    @PostMapping("/logout")
    public Map<String, Boolean> logout(HttpServletRequest request, HttpServletResponse response) {
        auth.logout(readSessionCookie(request));
        ResponseCookie clear =
                ResponseCookie.from(SESSION_COOKIE, "")
                        .httpOnly(true)
                        .sameSite("Lax")
                        .path("/")
                        .maxAge(0)
                        .secure(cookieSecure)
                        .build();
        response.addHeader(HttpHeaders.SET_COOKIE, clear.toString());
        return Map.of("loggedOut", true);
    }

    /** 当前登录用户。 */
    @GetMapping("/me")
    public UserView me(@RequestAttribute(CurrentUser.ATTRIBUTE) CurrentUser user) {
        return new UserView(user.id(), user.username(), user.display(), user.role().code());
    }

    private void setSessionCookie(HttpServletResponse response, String token) {
        Duration ttl = auth.sessionTtl();
        ResponseCookie cookie =
                ResponseCookie.from(SESSION_COOKIE, token)
                        .httpOnly(true)
                        .sameSite("Lax")
                        .path("/")
                        .maxAge(ttl)
                        .secure(cookieSecure)
                        .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static String readSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (SESSION_COOKIE.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private static UserView toView(AppUser user) {
        return new UserView(
                user.id(),
                user.username(),
                user.displayName() == null ? user.username() : user.displayName(),
                user.role().code());
    }

    /**
     * 注册请求。
     *
     * @param username 登录名
     * @param password 明文密码
     * @param displayName 显示名，可为空
     */
    public record RegisterRequest(String username, String password, String displayName) {}

    /**
     * 登录请求。
     *
     * @param username 登录名
     * @param password 明文密码
     */
    public record LoginRequest(String username, String password) {}

    /**
     * 登录/注册结果。
     *
     * @param user 账号信息
     * @param firstAdmin 是不是刚创建的第一个管理员
     */
    public record AuthResponse(UserView user, boolean firstAdmin) {}

    /**
     * 账号信息。
     *
     * @param id 账号 id
     * @param username 登录名
     * @param displayName 显示名
     * @param role admin / user
     */
    public record UserView(String id, String username, String displayName, String role) {}
}
