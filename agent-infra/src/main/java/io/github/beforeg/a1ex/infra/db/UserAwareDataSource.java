package io.github.beforeg.a1ex.infra.db;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;
import javax.sql.DataSource;

/**
 * 按当前登录账号路由的数据源。
 *
 * <p>没有账号上下文时（应用启动、单元测试、后台维护）使用传入的默认数据源（中心库），保持单用户模式的行为； 有上下文时按 {@link UserDatabaseRegistry}
 * 取对应账号的库。
 *
 * <p>这是「一个账号一个库」方案的关键：仓储的 SQL 全都不用改，隔离由连接路由保证。
 */
public final class UserAwareDataSource implements DataSource {

    private final UserDatabaseRegistry registry;
    private final DataSource fallback;

    public UserAwareDataSource(UserDatabaseRegistry registry, DataSource fallback) {
        this.registry = registry;
        this.fallback = fallback;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return resolve().getConnection();
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return resolve().getConnection(username, password);
    }

    private DataSource resolve() {
        return UserContext.current().map(registry::forUser).orElse(fallback);
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return fallback.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        fallback.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        fallback.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return fallback.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return fallback.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        return iface.isInstance(this) ? iface.cast(this) : fallback.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return iface.isInstance(this) || fallback.isWrapperFor(iface);
    }
}
