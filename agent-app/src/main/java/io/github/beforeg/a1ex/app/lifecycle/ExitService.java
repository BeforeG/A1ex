package io.github.beforeg.a1ex.app.lifecycle;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Service;

/**
 * 让界面能退出应用。
 *
 * <p>不能直接在请求线程里 {@code System.exit}：那样浏览器可能拿不到响应、日志来不及刷。这里先让接口正常返回， 200 毫秒后在单独的虚拟线程里关闭 Spring
 * 上下文（触发 SQLite 连接池等资源释放），再结束进程。重复点击只退出一次。
 */
@Service
public class ExitService {

    private static final Logger log = LoggerFactory.getLogger(ExitService.class);

    /** 留给 HTTP 响应写回的时间。 */
    private static final long DELAY_MILLIS = 200;

    private final ConfigurableApplicationContext context;
    private final AtomicBoolean exiting = new AtomicBoolean(false);

    public ExitService(ConfigurableApplicationContext context) {
        this.context = context;
    }

    /** 安排退出；已经安排过就直接忽略。 */
    public void exitAsync() {
        if (!exiting.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual()
                .name("a1ex-exit")
                .start(() -> {
                    sleep();
                    log.info("应用退出：关闭 Spring 上下文");
                    try {
                        context.close();
                    } catch (RuntimeException e) {
                        log.warn("关闭 Spring 上下文时报错：{}", e.getMessage());
                    }
                    System.exit(0);
                });
    }

    private static void sleep() {
        try {
            Thread.sleep(DELAY_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
