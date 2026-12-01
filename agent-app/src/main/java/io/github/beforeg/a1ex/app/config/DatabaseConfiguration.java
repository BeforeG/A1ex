package io.github.beforeg.a1ex.app.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.beforeg.a1ex.infra.config.DataDirectory;
import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.db.SqliteUrls;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * SQLite 数据源与数据库迁移。
 *
 * <p>数据库文件放在数据目录的 {@code agent.db}；启动时先建连接池、再跑 Flyway，全部成功后才把 {@link JdbcClient} 交给其他
 * Bean，避免别处先拿到一个还没建表的库。
 */
@Configuration(proxyBeanMethods = false)
public class DatabaseConfiguration {

    private static final Logger log = LoggerFactory.getLogger(DatabaseConfiguration.class);

    /** 连接池。SQLite 写入是串行的，4 个连接足够本地单用户使用。 */
    @Bean(destroyMethod = "close")
    public HikariDataSource dataSource(DataDirectory dataDirectory) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(SqliteUrls.jdbcUrl(dataDirectory.databaseFile()));
        config.setPoolName("a1ex-sqlite");
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }

    /** 启动时执行迁移脚本。 */
    @Bean
    public DatabaseMigrator databaseMigrator(DataSource dataSource, DataDirectory dataDirectory) {
        DatabaseMigrator migrator = new DatabaseMigrator(dataSource);
        int applied = migrator.migrate();
        log.info(
                "数据库就绪：{}（本次执行 {} 个迁移脚本，当前版本 {}）",
                dataDirectory.databaseFile(),
                applied,
                migrator.currentVersion());
        return migrator;
    }

    /** 访问数据库的统一入口；依赖迁移完成，保证拿到的一定是建好表的库。 */
    @Bean
    public JdbcClient jdbcClient(DataSource dataSource, DatabaseMigrator databaseMigrator) {
        return JdbcClient.create(dataSource);
    }
}
