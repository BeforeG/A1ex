package io.github.beforeg.a1ex.infra.settings;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * {@code setting} 表的读写：一个简单的键值表，值是字符串。
 *
 * <p>只用 JDBC，不依赖 Spring，方便在 agent-infra 里测试。
 */
public final class SettingsRepository {

    private final DataSource dataSource;

    public SettingsRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /** 读取一个配置项。 */
    public Optional<String> find(String key) {
        Objects.requireNonNull(key, "key");
        String sql = "SELECT value FROM setting WHERE key = ?";
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, key);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? Optional.ofNullable(rows.getString(1)) : Optional.empty();
            }
        } catch (java.sql.SQLException e) {
            throw new SettingsException("读取配置失败：" + key + "（" + e.getMessage() + "）", e);
        }
    }

    /** 读取配置，没有就用默认值。 */
    public String getOrDefault(String key, String fallback) {
        return find(key).filter(value -> !value.isBlank()).orElse(fallback);
    }

    /** 写入配置（存在就更新）。 */
    public void put(String key, String value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        String sql =
                """
                INSERT INTO setting (key, value, updated_at) VALUES (?, ?, ?)
                ON CONFLICT (key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
                """;
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, key);
            statement.setString(2, value);
            statement.setString(3, Instant.now().toString());
            statement.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new SettingsException("写入配置失败：" + key + "（" + e.getMessage() + "）", e);
        }
    }

    /** 删除配置项（不存在也算成功）。 */
    public void delete(String key) {
        Objects.requireNonNull(key, "key");
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement("DELETE FROM setting WHERE key = ?")) {
            statement.setString(1, key);
            statement.executeUpdate();
        } catch (java.sql.SQLException e) {
            throw new SettingsException("删除配置失败：" + key + "（" + e.getMessage() + "）", e);
        }
    }

    /** 全部配置，按 key 排序。 */
    public Map<String, String> findAll() {
        Map<String, String> values = new LinkedHashMap<>();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement("SELECT key, value FROM setting ORDER BY key");
                var rows = statement.executeQuery()) {
            while (rows.next()) {
                values.put(rows.getString(1), rows.getString(2));
            }
        } catch (java.sql.SQLException e) {
            throw new SettingsException("读取全部配置失败（" + e.getMessage() + "）", e);
        }
        return values;
    }
}
