package io.github.beforeg.a1ex.infra.db;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import org.sqlite.SQLiteDataSource;

/**
 * 每个账号一个 SQLite 数据库。
 *
 * <p>目录布局：{@code users/<账号id>/agent.db}；没有 {@code user_id} 列、不靠 SQL 过滤，账号之间物理隔离。
 * 第一个注册的管理员沿用原来的中心库（{@code <data-dir>/agent.db}），老数据无需迁移。
 *
 * <p>同一个账号的库在进程内缓存，第一次访问时自动建目录、跑 Flyway 迁移。SQLite 写入串行、库很小， 直接开连接比给每个账号维护连接池更简单。
 */
public final class UserDatabaseRegistry {

    /** 数据库文件名。 */
    public static final String DATABASE_FILE = "agent.db";

    private final Path usersRoot;
    private final DataSource legacyDataSource;
    private final Map<String, DataSource> databases = new ConcurrentHashMap<>();
    private final Set<String> migrated = ConcurrentHashMap.newKeySet();
    private volatile String legacyAdminId;

    /**
     * @param usersRoot 每账号数据库的根目录（例如 {@code <data-dir>/users}）
     * @param legacyDataSource 中心库（老数据/第一个管理员）
     */
    public UserDatabaseRegistry(Path usersRoot, DataSource legacyDataSource) {
        this.usersRoot = usersRoot.toAbsolutePath().normalize();
        this.legacyDataSource = legacyDataSource;
    }

    /** 第一个注册的管理员继承老的中心库。 */
    public void assignLegacyAdmin(String userId) {
        this.legacyAdminId = userId;
    }

    /** 是否中心库的账号（第一个管理员）。 */
    public boolean isLegacyAdmin(String userId) {
        return userId != null && userId.equals(legacyAdminId);
    }

    /**
     * 取某个账号的数据源。
     *
     * @param userId 账号 id
     * @return 该账号的 SQLite 数据源（已迁移）
     */
    public DataSource forUser(String userId) {
        if (isLegacyAdmin(userId)) {
            return legacyDataSource;
        }
        return databases.computeIfAbsent(userId, this::openUserDatabase);
    }

    private DataSource openUserDatabase(String userId) {
        Path databaseFile = usersRoot.resolve(userId).resolve(DATABASE_FILE);
        try {
            Files.createDirectories(databaseFile.getParent());
        } catch (IOException e) {
            throw new UncheckedIOException("创建账号数据目录失败：" + databaseFile.getParent(), e);
        }
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(SqliteUrls.jdbcUrl(databaseFile));
        if (migrated.add(userId)) {
            new DatabaseMigrator(dataSource).migrate();
        }
        return dataSource;
    }
}
