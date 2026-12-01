package io.github.beforeg.a1ex.app.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 健康检查接口，供前端启动自检与发布验收脚本使用。 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final String version;

    public HealthController(@Value("${a1ex.version:dev}") String version) {
        this.version = version;
    }

    @GetMapping("/health")
    public Health health() {
        return new Health("ok", "a1ex", version);
    }

    /**
     * 健康检查响应体。
     *
     * @param status 固定为 {@code ok}
     * @param name 应用名
     * @param version 构建版本号
     */
    public record Health(String status, String name, String version) {}
}
