package io.github.beforeg.a1ex.app.security;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * 装配本地访问守卫，并在启动完成后把入口链接打到控制台。
 *
 * <p>链接里带一次性启动令牌；打开它才会拿到会话 Cookie，之后直接访问根地址也认这个 Cookie。
 */
@Configuration(proxyBeanMethods = false)
public class LocalAccessConfiguration {

    private static final Logger log = LoggerFactory.getLogger(LocalAccessConfiguration.class);

    @Bean
    public LocalAccessGuard localAccessGuard() {
        return new LocalAccessGuard();
    }

    @Bean
    public FilterRegistrationBean<LocalAccessFilter> localAccessFilter(
            LocalAccessGuard guard,
            @Value("${a1ex.security.extra-origins:}") String extraOriginsProperty) {
        FilterRegistrationBean<LocalAccessFilter> registration =
                new FilterRegistrationBean<>(
                        new LocalAccessFilter(guard, parseOrigins(extraOriginsProperty)));
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setName("localAccessFilter");
        return registration;
    }

    /** 逗号分隔的额外 Origin，例如开发模式下的 {@code http://127.0.0.1:5173}。 */
    private static Set<String> parseOrigins(String property) {
        if (property == null || property.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(property.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** 启动后打印入口链接，方便从控制台或启动器打开。用 server.port，命令行改端口时链接也跟着变。 */
    @Bean
    public ApplicationRunner launchUrlPrinter(
            LocalAccessGuard guard, @Value("${server.port:8080}") int port) {
        return args -> {
            String url = "http://127.0.0.1:" + port + "/auth?token=" + guard.launchToken();
            log.info("在浏览器打开以下链接进入 A1ex：{}", url);
        };
    }
}
