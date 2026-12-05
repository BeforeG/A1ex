package io.github.beforeg.a1ex.app.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** 客户端 IP 解析：只有受信任代理的 X-Forwarded-For 才被采信。 */
@DisplayName("客户端 IP 解析")
class ClientIpResolverTest {

    @Test
    @DisplayName("直连地址不是代理时忽略 X-Forwarded-For，防伪造")
    void ignoresForwardedHeaderFromUntrusted() {
        ClientIpResolver resolver = new ClientIpResolver(Set.of("127.0.0.1"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.9");
        request.addHeader("X-Forwarded-For", "198.51.100.1");

        assertThat(resolver.resolve(request)).isEqualTo("203.0.113.9");
    }

    @Test
    @DisplayName("反向代理来的请求取 X-Forwarded-For 里的客户端地址")
    void usesForwardedHeaderFromTrustedProxy() {
        ClientIpResolver resolver = new ClientIpResolver(Set.of("127.0.0.1"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "198.51.100.7, 127.0.0.1");

        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.7");
    }

    @Test
    @DisplayName("链全是受信任代理时退回直连地址；没有头也一样")
    void fallsBackWhenNoClientAddress() {
        ClientIpResolver resolver = new ClientIpResolver(Set.of("127.0.0.1"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "127.0.0.1");

        assertThat(resolver.resolve(request)).isEqualTo("127.0.0.1");

        MockHttpServletRequest noHeader = new MockHttpServletRequest();
        noHeader.setRemoteAddr("127.0.0.1");
        assertThat(resolver.resolve(noHeader)).isEqualTo("127.0.0.1");
    }

    @Test
    @DisplayName("默认只信任回环地址，可配置多个")
    void parsesTrustedProxies() {
        assertThat(ClientIpResolver.parse("")).contains("127.0.0.1", "::1");
        assertThat(ClientIpResolver.parse("10.0.0.5, 192.168.1.2"))
                .containsExactlyInAnyOrder("10.0.0.5", "192.168.1.2");
    }
}
