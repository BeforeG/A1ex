package io.github.beforeg.a1ex.app.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用启动令牌换取会话 Cookie。
 *
 * <p>浏览器打开 {@code http://127.0.0.1:<port>/auth?token=<启动令牌>}，这里把它换成 HttpOnly + SameSite=Strict 的会话
 * Cookie，然后重定向到首页，令牌本身不再出现在地址栏里。
 */
@RestController
public class LocalAuthController {

    private final LocalAccessGuard guard;

    public LocalAuthController(LocalAccessGuard guard) {
        this.guard = guard;
    }

    @GetMapping("/auth")
    public void authenticate(
            @RequestParam(name = "token", required = false) String token,
            HttpServletResponse response)
            throws IOException {
        if (!guard.matchesLaunchToken(token)) {
            response.setStatus(401);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("text/plain; charset=UTF-8");
            response.getWriter().write("令牌无效或已过期：请用启动应用时打开的最新链接进入。");
            return;
        }

        ResponseCookie cookie =
                ResponseCookie.from(LocalAccessGuard.SESSION_COOKIE, guard.startSession())
                        .httpOnly(true)
                        .sameSite("Strict")
                        .path("/")
                        .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.sendRedirect("/");
    }
}
