package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.app.auth.AuthRateLimiter;
import io.github.beforeg.a1ex.app.security.SessionAuthFilter;
import io.github.beforeg.a1ex.infra.auth.UserRepository;
import io.github.beforeg.a1ex.infra.auth.UserSessionRepository;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** 账号、会话与访问过滤器的装配。 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    @Bean
    public UserRepository userRepository(
            @Qualifier("authDataSource") DataSource dataSource, DatabaseMigrator migrator) {
        return new UserRepository(dataSource);
    }

    @Bean
    public UserSessionRepository userSessionRepository(
            @Qualifier("authDataSource") DataSource dataSource, DatabaseMigrator migrator) {
        return new UserSessionRepository(dataSource);
    }

    @Bean
    public AuthRateLimiter authRateLimiter() {
        return new AuthRateLimiter();
    }

    /** 真实客户端 IP 解析（反向代理后用）。 */
    @Bean
    public io.github.beforeg.a1ex.app.security.ClientIpResolver clientIpResolver(
            @Value("${a1ex.security.trusted-proxies:}") String trustedProxies) {
        return new io.github.beforeg.a1ex.app.security.ClientIpResolver(
                io.github.beforeg.a1ex.app.security.ClientIpResolver.parse(trustedProxies));
    }

    @Bean
    public FilterRegistrationBean<SessionAuthFilter> sessionAuthFilter(
            UserRepository users,
            UserSessionRepository sessions,
            @Value("${a1ex.security.allowed-hosts:}") String allowedHosts,
            @Value("${a1ex.security.allowed-origins:}") String allowedOrigins,
            @Value("${a1ex.auth.session-days:7}") long sessionDays,
            @Value("${a1ex.security.hsts-enabled:false}") boolean hstsEnabled) {
        SessionAuthFilter filter =
                new SessionAuthFilter(
                        users,
                        sessions,
                        split(allowedHosts),
                        split(allowedOrigins),
                        Duration.ofDays(Math.max(1, sessionDays)),
                        hstsEnabled);
        FilterRegistrationBean<SessionAuthFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setName("sessionAuthFilter");
        return registration;
    }

    /** 启动后打印入口地址，提示第一个注册的账号会成为管理员。 */
    @Bean
    public ApplicationRunner authStartupPrinter(@Value("${server.port:8080}") int port) {
        return args -> log.info("A1ex 已启动：请在浏览器打开 http://<服务器地址>:{} 注册/登录；第一个注册的账号自动成为管理员。", port);
    }

    private static Set<String> split(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(entry -> !entry.isEmpty())
                .map(entry -> entry.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }
}
