package io.github.beforeg.a1ex.app.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** 会话过滤器里的 Host / Origin / 公开路径规则（防 DNS rebinding 与跨站）。 */
@DisplayName("访问过滤规则")
class SessionAuthFilterTest {

    private static final Set<String> NO_EXTRA = Set.of();

    @Test
    @DisplayName("默认只允许本机 Host；配置的域名/IP 也允许")
    void hostRules() {
        assertThat(SessionAuthFilter.isHostAllowed("127.0.0.1:8080", 8080, NO_EXTRA)).isTrue();
        assertThat(SessionAuthFilter.isHostAllowed("localhost:8080", 8080, NO_EXTRA)).isTrue();
        assertThat(SessionAuthFilter.isHostAllowed("evil.example.com", 8080, NO_EXTRA)).isFalse();
        assertThat(SessionAuthFilter.isHostAllowed(null, 8080, NO_EXTRA)).isFalse();

        Set<String> extra = Set.of("a1ex.example.com");
        assertThat(SessionAuthFilter.isHostAllowed("a1ex.example.com", 8080, extra)).isTrue();
        assertThat(SessionAuthFilter.isHostAllowed("a1ex.example.com:443", 8080, extra)).isTrue();
        assertThat(SessionAuthFilter.isHostAllowed("other.example.com", 8080, extra)).isFalse();
    }

    @Test
    @DisplayName("Origin 缺省放行；本机、同源、白名单放行；其它拒绝")
    void originRules() {
        SessionAuthFilter filter = filter();

        MockHttpServletRequest sameOrigin = request("127.0.0.1:8080", "http://127.0.0.1:8080");
        assertThat(filter.isOriginAllowed(sameOrigin, 8080, NO_EXTRA)).isTrue();

        MockHttpServletRequest publicSameOrigin =
                request("a1ex.example.com", "https://a1ex.example.com");
        assertThat(filter.isOriginAllowed(publicSameOrigin, 443, NO_EXTRA)).isTrue();

        MockHttpServletRequest evil = request("127.0.0.1:8080", "https://evil.example.com");
        assertThat(filter.isOriginAllowed(evil, 8080, NO_EXTRA)).isFalse();

        MockHttpServletRequest configured = request("127.0.0.1:8080", "http://127.0.0.1:5173");
        assertThat(filter.isOriginAllowed(configured, 8080, Set.of("http://127.0.0.1:5173")))
                .isTrue();

        MockHttpServletRequest noOrigin = request("127.0.0.1:8080", null);
        assertThat(filter.isOriginAllowed(noOrigin, 8080, NO_EXTRA)).isTrue();
    }

    @Test
    @DisplayName("公开路径只有健康检查、登录注册登出与静态资源")
    void publicPaths() {
        assertThat(SessionAuthFilter.isPublicPath("/api/health")).isTrue();
        assertThat(SessionAuthFilter.isPublicPath("/api/auth/login")).isTrue();
        assertThat(SessionAuthFilter.isPublicPath("/api/auth/register")).isTrue();
        assertThat(SessionAuthFilter.isPublicPath("/api/auth/logout")).isTrue();
        assertThat(SessionAuthFilter.isPublicPath("/index.html")).isTrue();
        assertThat(SessionAuthFilter.isPublicPath("/assets/app.js")).isTrue();
        assertThat(SessionAuthFilter.isPublicPath("/api/settings")).isFalse();
        assertThat(SessionAuthFilter.isPublicPath("/api/auth/me")).isFalse();
        assertThat(SessionAuthFilter.isPublicPath("/api/conversations")).isFalse();
    }

    private static SessionAuthFilter filter() {
        return new SessionAuthFilter(
                null, null, Set.of(), Set.of(), java.time.Duration.ofDays(7), false);
    }

    private static MockHttpServletRequest request(String host, String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Host", host);
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        return request;
    }
}
