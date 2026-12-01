package io.github.beforeg.a1ex.infra.memory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/**
 * {@code memory} 表的读写。
 *
 * <p>模型提取出来的记忆先以 {@link MemoryStatus#PENDING} 入库；确认后才变成 {@link MemoryStatus#CONFIRMED}，
 * 画像只读已确认的。删除是物理删除，删除后下一次组装提示就看不到它了。
 */
public final class MemoryRepository {

    private final DataSource dataSource;

    public MemoryRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 按 id 查一条记忆。 */
    public Optional<MemoryEntry> find(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, kind, content, status, created_at, confirmed_at"
                                        + " FROM memory WHERE id = ?")) {
            statement.setString(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (Exception e) {
            throw new MemoryException("查询记忆失败：" + e.getMessage(), e);
        }
    }

    /** 全部记忆，新创建的在前。 */
    public List<MemoryEntry> list() {
        return query(
                "SELECT id, kind, content, status, created_at, confirmed_at"
                        + " FROM memory ORDER BY created_at DESC",
                null);
    }

    /** 按状态查记忆，新创建的在前。 */
    public List<MemoryEntry> listByStatus(MemoryStatus status) {
        return query(
                "SELECT id, kind, content, status, created_at, confirmed_at"
                        + " FROM memory WHERE status = ? ORDER BY created_at DESC",
                status.code());
    }

    /**
     * 已确认的记忆，最近确认的在前。画像注入只读这一份。
     *
     * @return 已确认记忆
     */
    public List<MemoryEntry> listConfirmed() {
        return query(
                "SELECT id, kind, content, status, created_at, confirmed_at"
                        + " FROM memory WHERE status = ? ORDER BY confirmed_at DESC, created_at DESC",
                MemoryStatus.CONFIRMED.code());
    }

    /** 某个状态的记忆数量。 */
    public int countByStatus(MemoryStatus status) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT COUNT(*) FROM memory WHERE status = ?")) {
            statement.setString(1, status.code());
            try (var result = statement.executeQuery()) {
                result.next();
                return result.getInt(1);
            }
        } catch (Exception e) {
            throw new MemoryException("统计记忆失败：" + e.getMessage(), e);
        }
    }

    /** 是否已经存在内容相同、且还没被拒绝的记忆（待确认或已确认），用来避免重复提示。 */
    public boolean existsActiveContent(String content) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT COUNT(*) FROM memory WHERE content = ?"
                                        + " AND status IN ('pending', 'confirmed')")) {
            statement.setString(1, content);
            try (var result = statement.executeQuery()) {
                result.next();
                return result.getInt(1) > 0;
            }
        } catch (Exception e) {
            throw new MemoryException("查询记忆失败：" + e.getMessage(), e);
        }
    }

    /**
     * 保存一条待确认记忆。
     *
     * @param kind 类型
     * @param content 正文
     * @return 新记忆 id
     */
    public String savePending(MemoryKind kind, String content) {
        String id = UUID.randomUUID().toString();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO memory (id, kind, content, status, created_at)"
                                        + " VALUES (?, ?, ?, ?, ?)")) {
            statement.setString(1, id);
            statement.setString(2, kind.code());
            statement.setString(3, content);
            statement.setString(4, MemoryStatus.PENDING.code());
            statement.setString(5, Instant.now().toString());
            statement.executeUpdate();
        } catch (Exception e) {
            throw new MemoryException("保存记忆失败：" + e.getMessage(), e);
        }
        return id;
    }

    /**
     * 确认一条待确认记忆。
     *
     * @param id 记忆 id
     * @return 是否真的发生了变化（不存在或不是待确认时返回 {@code false}）
     */
    public boolean confirm(String id) {
        return updateStatus(id, MemoryStatus.PENDING, MemoryStatus.CONFIRMED, true);
    }

    /**
     * 拒绝一条待确认记忆。
     *
     * @param id 记忆 id
     * @return 是否真的发生了变化
     */
    public boolean reject(String id) {
        return updateStatus(id, MemoryStatus.PENDING, MemoryStatus.REJECTED, false);
    }

    /** 删除一条记忆（任何状态都可以删）。 */
    public boolean delete(String id) {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement("DELETE FROM memory WHERE id = ?")) {
            statement.setString(1, id);
            return statement.executeUpdate() > 0;
        } catch (Exception e) {
            throw new MemoryException("删除记忆失败：" + e.getMessage(), e);
        }
    }

    private boolean updateStatus(
            String id, MemoryStatus from, MemoryStatus to, boolean setConfirmedAt) {
        String sql =
                setConfirmedAt
                        ? "UPDATE memory SET status = ?, confirmed_at = ? WHERE id = ? AND status = ?"
                        : "UPDATE memory SET status = ? WHERE id = ? AND status = ?";
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, to.code());
            if (setConfirmedAt) {
                statement.setString(index++, Instant.now().toString());
            }
            statement.setString(index++, id);
            statement.setString(index, from.code());
            return statement.executeUpdate() > 0;
        } catch (Exception e) {
            throw new MemoryException("更新记忆状态失败：" + e.getMessage(), e);
        }
    }

    private List<MemoryEntry> query(String sql, String parameter) {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            if (parameter != null) {
                statement.setString(1, parameter);
            }
            try (var result = statement.executeQuery()) {
                List<MemoryEntry> entries = new ArrayList<>();
                while (result.next()) {
                    entries.add(map(result));
                }
                return List.copyOf(entries);
            }
        } catch (Exception e) {
            throw new MemoryException("读取记忆失败：" + e.getMessage(), e);
        }
    }

    private static MemoryEntry map(java.sql.ResultSet result) throws java.sql.SQLException {
        String confirmedAt = result.getString("confirmed_at");
        return new MemoryEntry(
                result.getString("id"),
                MemoryKind.fromCode(result.getString("kind")),
                result.getString("content"),
                MemoryStatus.fromCode(result.getString("status")),
                Instant.parse(result.getString("created_at")),
                confirmedAt == null ? null : Instant.parse(confirmedAt));
    }
}
