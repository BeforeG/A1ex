package io.github.beforeg.a1ex.infra.db;

import java.nio.file.Path;
import java.util.Objects;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;

/**
 * 用 Flyway 建表 / 升级表结构。
 *
 * <p>脚本放在 {@code classpath:db/migration}，命名 {@code V<版本>__<说明>.sql}。每次启动都会跑一遍 {@link
 * #migrate()}，已经执行过的脚本会被跳过，所以可以放心重复调用。
 */
public final class DatabaseMigrator {

    /** 迁移脚本的 classpath 位置。 */
    public static final String MIGRATION_LOCATION = "classpath:db/migration";

    private final Flyway flyway;

    /**
     * @param jdbcUrl 由 {@link SqliteUrls#jdbcUrl(Path)} 生成的连接串
     */
    public DatabaseMigrator(String jdbcUrl) {
        Objects.requireNonNull(jdbcUrl, "jdbcUrl");
        this.flyway = configure(Flyway.configure().dataSource(jdbcUrl, null, null));
    }

    /**
     * 复用已有的连接池做迁移。
     *
     * @param dataSource 应用的数据源
     */
    public DatabaseMigrator(javax.sql.DataSource dataSource) {
        Objects.requireNonNull(dataSource, "dataSource");
        this.flyway = configure(Flyway.configure().dataSource(dataSource));
    }

    private static Flyway configure(
            org.flywaydb.core.api.configuration.FluentConfiguration configuration) {
        return configuration
                .locations(MIGRATION_LOCATION)
                .baselineOnMigrate(false)
                .validateMigrationNaming(true)
                .load();
    }

    /**
     * 执行尚未应用的迁移。
     *
     * @return 本次执行的脚本数量，0 表示数据库已是最新
     */
    public int migrate() {
        MigrateResult result = flyway.migrate();
        return result.migrationsExecuted;
    }

    /** 已有数据库结构的最新版本号，没有执行过任何脚本时返回 {@code 0}。 */
    public String currentVersion() {
        return flyway.info().current() == null
                ? "0"
                : String.valueOf(flyway.info().current().getVersion());
    }
}
