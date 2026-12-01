package io.github.beforeg.a1ex.infra.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.beforeg.a1ex.core.tool.ToolException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 网页地址策略：本机、内网与保留地址都必须被拒绝。 */
@DisplayName("网页访问策略")
class PublicWebAddressPolicyTest {

    private final PublicWebAddressPolicy policy = new PublicWebAddressPolicy();

    @Test
    @DisplayName("只允许 http/https")
    void rejectsOtherSchemes() {
        assertThatThrownBy(() -> policy.check(URI.create("ftp://example.com/a")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("只支持 http/https");
        assertThatThrownBy(() -> policy.check(URI.create("file:///C:/Windows/win.ini")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("只支持 http/https");
        assertThatThrownBy(() -> policy.check(URI.create("javascript:alert(1)")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("只支持 http/https");
    }

    @Test
    @DisplayName("缺少主机名或带用户名密码的网址被拒绝")
    void rejectsMalformedUrls() {
        assertThatThrownBy(() -> policy.check(URI.create("http:///a")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("缺少主机名");
        assertThatThrownBy(() -> policy.check(URI.create("http://user:pass@example.com/")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("用户名和密码");
    }

    @Test
    @DisplayName("本机地址被拒绝")
    void rejectsLoopback() {
        assertThatThrownBy(() -> policy.check(URI.create("http://127.0.0.1:8080/a")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("本机或内网");
        assertThatThrownBy(() -> policy.check(URI.create("http://[::1]/a")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("本机或内网");
        assertThatThrownBy(() -> policy.check(URI.create("http://localhost:8080/a")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("本机或内网");
    }

    @Test
    @DisplayName("内网与保留地址被拒绝")
    void rejectsPrivateRanges() {
        for (String host :
                new String[] {
                    "10.0.0.1",
                    "172.16.0.1",
                    "172.31.255.254",
                    "192.168.1.1",
                    "169.254.1.1",
                    "100.64.0.1",
                    "198.18.0.1",
                    "198.51.100.7",
                    "203.0.113.7",
                    "192.0.0.8",
                    "0.0.0.0",
                    "224.0.0.1",
                    "240.0.0.1",
                    "[::ffff:127.0.0.1]"
                }) {
            assertThatThrownBy(() -> policy.check(URI.create("http://" + host + "/")))
                    .as("地址 %s", host)
                    .isInstanceOf(ToolException.class)
                    .hasMessageContaining("本机或内网");
        }
    }

    @Test
    @DisplayName("公网 IPv4 与 IPv6 字面量放行")
    void allowsPublicAddresses() {
        assertThat(policy.check(URI.create("http://8.8.8.8/a"))).isNotNull();
        assertThat(policy.check(URI.create("https://1.1.1.1/"))).isNotNull();
        assertThat(policy.check(URI.create("http://[2606:4700:4700::1111]/"))).isNotNull();
    }

    @Test
    @DisplayName("地址判断覆盖常见保留段")
    void classifiesAddresses() throws UnknownHostException {
        assertThat(PublicWebAddressPolicy.isBlockedAddress(InetAddress.getByName("127.0.0.1")))
                .isTrue();
        assertThat(PublicWebAddressPolicy.isBlockedAddress(InetAddress.getByName("192.168.0.1")))
                .isTrue();
        assertThat(PublicWebAddressPolicy.isBlockedAddress(InetAddress.getByName("172.20.0.1")))
                .isTrue();
        assertThat(PublicWebAddressPolicy.isBlockedAddress(InetAddress.getByName("100.100.0.1")))
                .isTrue();
        assertThat(PublicWebAddressPolicy.isBlockedAddress(InetAddress.getByName("203.0.113.9")))
                .isTrue();
        assertThat(PublicWebAddressPolicy.isBlockedAddress(InetAddress.getByName("8.8.8.8")))
                .isFalse();
        assertThat(PublicWebAddressPolicy.isBlockedAddress(InetAddress.getByName("1.1.1.1")))
                .isFalse();
    }

    @Test
    @DisplayName("不能解析的域名给出可读错误")
    void rejectsUnknownHost() {
        assertThatThrownBy(
                        () -> policy.check(URI.create("http://this-host-does-not-exist.invalid/")))
                .isInstanceOf(ToolException.class)
                .hasMessageContaining("无法解析域名");
    }
}
