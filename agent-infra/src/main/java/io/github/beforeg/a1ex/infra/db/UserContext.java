package io.github.beforeg.a1ex.infra.db;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * 当前请求/任务所属的账号 id。
 *
 * <p>多用户版每个账号一个 SQLite 库，数据源按这里保存的账号路由。请求线程由 {@code SessionAuthFilter} 设置； 虚拟线程（对话、导入、定时任务）不会自动继承
 * ThreadLocal，必须用 {@link #callAs}/{@link #runAs} 显式传进去。
 *
 * <p>没有账号上下文时（启动期、单元测试直接构造仓储）路由到中心库，等价于单用户模式。
 */
public final class UserContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private UserContext() {}

    /** 设置当前账号（由登录过滤器调用）。 */
    public static void set(String userId) {
        CURRENT.set(userId);
    }

    /** 清掉当前账号；务必在 finally 里调用，避免线程池串号。 */
    public static void clear() {
        CURRENT.remove();
    }

    /** 当前账号；不在请求/任务上下文时为空。 */
    public static Optional<String> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** 当前账号，必须存在（异步任务里恢复上下文时用）。 */
    public static String require() {
        String userId = CURRENT.get();
        if (userId == null) {
            throw new IllegalStateException("当前没有登录用户上下文");
        }
        return userId;
    }

    /**
     * 以指定账号身份执行一段有返回值的逻辑。
     *
     * @param userId 账号 id
     * @param action 逻辑
     * @return 逻辑结果
     */
    public static <T> T callAs(String userId, Supplier<T> action) {
        String previous = CURRENT.get();
        CURRENT.set(userId);
        try {
            return action.get();
        } finally {
            restore(previous);
        }
    }

    /**
     * 以指定账号身份执行一段逻辑。
     *
     * @param userId 账号 id
     * @param action 逻辑
     */
    public static void runAs(String userId, Runnable action) {
        callAs(
                userId,
                () -> {
                    action.run();
                    return null;
                });
    }

    private static void restore(String previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
