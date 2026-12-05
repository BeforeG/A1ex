package io.github.beforeg.a1ex.app.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 取真实客户端 IP，用于登录/注册限流。
 *
 * <p>应用部署在反向代理后面时，{@code request.getRemoteAddr()} 是代理的地址，所有用户会共用一个限流 key。 只有在「直连地址是受信任代理」时才相信
 * {@code X-Forwarded-For}，并从右往左取第一个非代理地址（最左边是客户端，但可能被伪造；
 * 受信任代理会自己追加，所以取最左边的客户端值，前提是代理会覆盖而不是透传用户提供的头）。
 *
 * <p>默认信任回环地址（同机 Caddy/nginx 常见）；其他部署通过 {@code a1ex.security.trusted-proxies} 配置。
 */
public final class ClientIpResolver {

    private final Set<String> trustedProxies;

    public ClientIpResolver(Set<String> trustedProxies) {
        this.trustedProxies = Set.copyOf(trustedProxies);
    }

    /**
     * 解析客户端 IP。
     *
     * @param request 当前请求
     * @return 客户端 IP；解析不出来时退回直连地址
     */
    public String resolve(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        if (remote == null || remote.isBlank()) {
            remote = "unknown";
        }
        if (!trustedProxies.contains(normalize(remote))) {
            return remote;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return remote;
        }
        for (String candidate : forwarded.split(",")) {
            String ip = stripPort(candidate.trim());
            if (!ip.isEmpty() && !trustedProxies.contains(normalize(ip))) {
                return ip;
            }
        }
        return remote;
    }

    /** 把逗号分隔的配置解析成集合。 */
    public static Set<String> parse(String property) {
        if (property == null || property.isBlank()) {
            return Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");
        }
        return Arrays.stream(property.split(","))
                .map(String::trim)
                .filter(entry -> !entry.isEmpty())
                .map(ClientIpResolver::normalize)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static String normalize(String ip) {
        return ip.trim().toLowerCase(Locale.ROOT);
    }

    private static String stripPort(String ip) {
        if (ip.startsWith("[")) {
            int end = ip.indexOf(']');
            return end > 0 ? ip.substring(1, end) : ip;
        }
        int colon = ip.lastIndexOf(':');
        if (colon > 0 && ip.indexOf(':') == colon) {
            return ip.substring(0, colon);
        }
        return ip;
    }
}
