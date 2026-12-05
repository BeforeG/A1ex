package io.github.beforeg.a1ex.app.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import io.github.beforeg.a1ex.infra.db.UserAwareDataSource;
import io.github.beforeg.a1ex.infra.db.UserDatabaseRegistry;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 数据源与迁移。
 *
 * <p>中心库 {@code <data-dir>/agent.db} 既存账号/会话，也是第一个管理员的业务库（沿用老数据）。其他账号各有一个 {@code
 * users/<账号id>/agent.db}；业务仓储拿到的 {@link DataSource} 是按当前登录用户路由的那种，SQL 不需要带 user_id。
 */
@Configuration(proxyBeanMethods = false)
public class DatabaseConfiguration {

    private static final Logger log = LoggerFactory.getLogger(DatabaseConfiguration.class);

    /** 中心库连接池（账号、会话 + 第一个管理员的业务数据）。 */
    @Bean(destroyMethod = "close")
    public HikariDataSource authDataSource(DataDirectory dataDirectory) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(SqliteUrls.jdbcUrl(dataDirectory.databaseFile()));
        config.setPoolName("a1ex-central-sqlite");
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }

    /** 启动时执行中心库迁移。 */
    @Bean
    public DatabaseMigrator databaseMigrator(
            @Qualifier("authDataSource") DataSource dataSource, DataDirectory dataDirectory) {
        DatabaseMigrator migrator = new DatabaseMigrator(dataSource);
        int applied = migrator.migrate();
        log.info(
                "中心数据库就绪：{}（本次执行 {} 个迁移脚本，当前版本 {}）",
                dataDirectory.databaseFile(),
                applied,
                migrator.currentVersion());
        return migrator;
    }

    /** 每账号数据库的注册表；第一个管理员绑定中心库，其他账号首次访问时自动建库迁移。 */
    @Bean
    public UserDatabaseRegistry userDatabaseRegistry(
            @Qualifier("authDataSource") DataSource centralDataSource,
            DataDirectory dataDirectory) {
        Path usersRoot = dataDirectory.root().resolve("users");
        return new UserDatabaseRegistry(usersRoot, centralDataSource);
    }

    /** 业务仓储使用的数据源：按当前登录用户路由；没有上下文时回落到中心库（启动/测试/维护任务）。 */
    @Bean
    @Primary
    public DataSource userDataSource(
            UserDatabaseRegistry registry,
            @Qualifier("authDataSource") DataSource centralDataSource) {
        return new UserAwareDataSource(registry, centralDataSource);
    }

    /** 账号相关的查询统一走中心库。 */
    @Bean
    public JdbcClient jdbcClient(
            @Qualifier("authDataSource") DataSource dataSource, DatabaseMigrator databaseMigrator) {
        return JdbcClient.create(dataSource);
    }
}
