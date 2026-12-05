package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 模型能力查询：界面据此决定图片入口是否可用。 */
@RestController
@RequestMapping("/api/settings")
public class CapabilitiesController {

    private final ModelSettingsResolver resolver;

    public CapabilitiesController(ModelSettingsResolver resolver) {
        this.resolver = resolver;
    }

    /** 当前模型是否支持图片输入；没配 Key 或查不到时按不支持处理。 */
    @GetMapping("/capabilities")
    public Map<String, Boolean> capabilities() {
        try {
            return Map.of("images", resolver.capabilities().images());
        } catch (RuntimeException e) {
            return Map.of("images", false);
        }
    }
}
