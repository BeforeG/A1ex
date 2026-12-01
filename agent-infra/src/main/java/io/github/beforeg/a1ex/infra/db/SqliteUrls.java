package io.github.beforeg.a1ex.infra.db;

import java.nio.file.Path;
import java.util.Objects;

/**
 * 拼 SQLite 的 JDBC 连接串。
 *
 * <p>连接参数直接写在 URL 里：sqlite-jdbc 会把不认识的参数当作 {@code PRAGMA} 执行，因此每个池化连接一开就是正确的设置。
 *
 * <ul>
 *   <li>{@code journal_mode=WAL}：读写并发更好，崩溃恢复更稳
 *   <li>{@code foreign_keys=on}：SQLite 默认不校验外键，必须显式打开
 *   <li>{@code busy_timeout=5000}：写锁冲突时最多等 5 秒再报错
 *   <li>{@code synchronous=normal}：WAL 下的常规耐久度，兼顾性能
 * </ul>
 */
public final class SqliteUrls {

    /** 打开外键、WAL、5 秒忙等待与常规同步级别。 */
    public static final String CONNECTION_PARAMETERS =
            "?foreign_keys=on&journal_mode=WAL&busy_timeout=5000&synchronous=normal";

    private SqliteUrls() {}

    /**
     * 生成数据库文件的 JDBC URL。
     *
     * @param databaseFile 例如 {@code D:\A1ex 数据\agent.db}
     * @return 形如 {@code jdbc:sqlite:D:\A1ex 数据\agent.db?foreign_keys=on&...}
     */
    public static String jdbcUrl(Path databaseFile) {
        Objects.requireNonNull(databaseFile, "databaseFile");
        return "jdbc:sqlite:" + databaseFile.toAbsolutePath().normalize() + CONNECTION_PARAMETERS;
    }
}
