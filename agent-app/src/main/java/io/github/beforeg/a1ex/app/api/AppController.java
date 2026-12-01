package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.lifecycle.ExitService;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 应用级操作：目前只有「退出应用」。 */
@RestController
@RequestMapping("/api/app")
public class AppController {

    private final ExitService exitService;

    public AppController(ExitService exitService) {
        this.exitService = exitService;
    }

    /** 退出应用：接口先返回，稍后进程结束；重复请求无副作用。 */
    @PostMapping("/exit")
    public Map<String, Object> exit() {
        exitService.exitAsync();
        return Map.of("exiting", true);
    }
}
