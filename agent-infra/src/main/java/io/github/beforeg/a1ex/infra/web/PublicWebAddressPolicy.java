package io.github.beforeg.a1ex.infra.web;

import io.github.beforeg.a1ex.core.tool.ToolException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * 只允许访问公网的网页抓取策略：本机、局域网、链路本地、保留地址全部拒绝。
 *
 * <p>计划要求「网页抓取禁止访问本机和内网地址（含重定向后）」。每次请求（包括每一跳重定向）都会先解析域名， 只要有任意一个解析结果落在禁止范围就拒绝，而不是连上去再判断。
 *
 * <p>已知限制：解析地址与真正建立连接之间有时间差，理论上存在 DNS 重绑定绕过；首版接受这个限制（个人本地工具， 攻击者需要控制 DNS），以后可以改成直接连解析出的 IP。
 */
public final class PublicWebAddressPolicy implements WebAddressPolicy {

    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");

    @Override
    public URI check(URI uri) {
        if (uri == null) {
            throw new ToolException("网址不能为空");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!ALLOWED_SCHEMES.contains(scheme)) {
            throw new ToolException("只支持 http/https 网址：" + uri);
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new ToolException("网址缺少主机名：" + uri);
        }
        if (uri.getUserInfo() != null) {
            throw new ToolException("网址里不能带用户名和密码：" + uri);
        }
        // URI.getHost() 对 IPv6 字面量会带方括号，InetAddress 不认
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new ToolException("无法解析域名：" + host, e);
        }
        if (addresses.length == 0) {
            throw new ToolException("域名没有解析结果：" + host);
        }
        for (InetAddress address : addresses) {
            if (isBlockedAddress(address)) {
                throw new ToolException(
                        "不能访问本机或内网地址（" + host + " 解析到 " + address.getHostAddress() + "）");
            }
        }
        return uri;
    }

    /** 地址是否属于本机/内网/保留范围。 */
    public static boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        return isBlockedIpv4(address.getAddress());
    }

    private static boolean isBlockedIpv4(byte[] bytes) {
        if (bytes.length == 16) {
            // IPv4 映射的 IPv6（::ffff:a.b.c.d）取后 4 字节按 IPv4 判断
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && (bytes[10] & 0xFF) == 0xFF && (bytes[11] & 0xFF) == 0xFF) {
                return isBlockedIpv4(new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]});
            }
            // fc00::/7 唯一本地地址、fe80::/10 链路本地、ff00::/8 多播
            if ((bytes[0] & 0xFE) == 0xFC) {
                return true;
            }
            if (bytes[0] == 0xFE && (bytes[1] & 0xC0) == 0x80) {
                return true;
            }
            return bytes[0] == 0xFF;
        }
        if (bytes.length != 4) {
            return true;
        }
        int first = bytes[0] & 0xFF;
        int second = bytes[1] & 0xFF;
        int third = bytes[2] & 0xFF;
        if (first == 0 || first == 10 || first == 127) {
            return true;
        }
        if (first == 100 && second >= 64 && second <= 127) {
            return true; // 100.64.0.0/10 运营商级 NAT
        }
        if (first == 169 && second == 254) {
            return true; // 169.254.0.0/16 链路本地
        }
        if (first == 172 && second >= 16 && second <= 31) {
            return true; // 172.16.0.0/12
        }
        if (first == 192 && second == 0 && third == 0) {
            return true; // 192.0.0.0/24
        }
        if (first == 192 && second == 168) {
            return true; // 192.168.0.0/16
        }
        if (first == 198 && (second == 18 || second == 19)) {
            return true; // 198.18.0.0/15 基准测试
        }
        if (first == 198 && second == 51 && third == 100) {
            return true; // 198.51.100.0/24 文档示例
        }
        if (first == 203 && second == 0 && third == 113) {
            return true; // 203.0.113.0/24 文档示例
        }
        // 224.0.0.0/4 多播、240.0.0.0/4 保留
        return first >= 224;
    }
}
