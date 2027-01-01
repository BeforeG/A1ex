package io.a1ex.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.a1ex.common.error.A1exException;
import io.a1ex.common.error.ErrorCode;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Supplier;

public final class SqliteDatabase implements AutoCloseable {
    private final HikariDataSource pool;
    private final ThreadLocal<Connection> current = new ThreadLocal<>();

    public SqliteDatabase(DataDirectoryLayout layout) {
        var sqlite = new SQLiteConfig();
        sqlite.enforceForeignKeys(true);
        sqlite.setBusyTimeout(5000);
        sqlite.setJournalMode(SQLiteConfig.JournalMode.WAL);
        sqlite.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        var source = new SQLiteDataSource(sqlite);
        source.setUrl("jdbc:sqlite:" + layout.database());
        var config = new HikariConfig();
        config.setDataSource(source);
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(1);
        pool = new HikariDataSource(config);
    }

    @FunctionalInterface
    public interface SqlWork<T> {
        T apply(Connection connection) throws SQLException;
    }

    public <T> T withConnection(SqlWork<T> work) {
        try {
            Connection active = current.get();
            if (active != null) return work.apply(active);
            try (var connection = pool.getConnection()) {
                return work.apply(connection);
            }
        } catch (SQLException e) {
            if ((e.getErrorCode() & 255) == 19) {
                throw new A1exException(ErrorCode.CONFLICT, "Database constraint violated", e);
            }
            throw new A1exException(ErrorCode.STORAGE_ERROR, "Database operation failed", e);
        }
    }

    /** Repository calls made on this thread join the outer transaction. */
    public <T> T transaction(Supplier<T> work) {
        if (current.get() != null) return work.get();
        return withConnection(connection -> {
            connection.setAutoCommit(false);
            current.set(connection);
            try {
                T result = work.get();
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error e) {
                try {
                    connection.rollback();
                } catch (SQLException failed) {
                    e.addSuppressed(failed);
                }
                throw e;
            } finally {
                current.remove();
            }
        });
    }

    public void checkpoint() {
        withConnection(c -> {
            try (var statement = c.createStatement();
                 var result = statement.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)")) {
                if (result.next() && result.getInt(1) != 0) throw new SQLException("Checkpoint busy");
            }
            return null;
        });
    }

    @Override
    public synchronized void close() {
        if (pool.isClosed()) return;
        try {
            checkpoint();
        } finally {
            pool.close();
        }
    }
}
