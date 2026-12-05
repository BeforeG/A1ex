package io.github.beforeg.a1ex.infra.auth;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** {@code app_user} 表的读写。 */
public final class UserRepository {

    private final DataSource dataSource;

    public UserRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 按登录名（小写）查账号。 */
    public Optional<AppUser> findByUsername(String username) {
        return queryOne("SELECT * FROM app_user WHERE username = ?", username);
    }

    /** 按 id 查账号。 */
    public Optional<AppUser> findById(String id) {
        return queryOne("SELECT * FROM app_user WHERE id = ?", id);
    }

    /** 账号总数（判断第一个注册者是不是管理员）。 */
    public int count() {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement("SELECT COUNT(*) FROM app_user");
                var result = statement.executeQuery()) {
            result.next();
            return result.getInt(1);
        } catch (Exception e) {
            throw new AuthStoreException("统计账号失败：" + e.getMessage(), e);
        }
    }

    /** 全部账号（管理员界面用）。 */
    public List<AppUser> list() {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement("SELECT * FROM app_user ORDER BY created_at")) {
            try (var result = statement.executeQuery()) {
                List<AppUser> users = new ArrayList<>();
                while (result.next()) {
                    users.add(map(result));
                }
                return List.copyOf(users);
            }
        } catch (Exception e) {
            throw new AuthStoreException("读取账号列表失败：" + e.getMessage(), e);
        }
    }

    /**
     * 创建账号。
     *
     * @param username 已规范化为小写
     * @param passwordHash 密码哈希
     * @param displayName 显示名，可为 {@code null}
     * @param role 角色
     * @return 新账号
     */
    public AppUser create(String username, String passwordHash, String displayName, UserRole role) {
        String id = UUID.randomUUID().toString();
        String createdAt = Instant.now().toString();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO app_user (id, username, password_hash, display_name,"
                                        + " role, enabled, created_at) VALUES (?, ?, ?, ?, ?, 1, ?)")) {
            statement.setString(1, id);
            statement.setString(2, username);
            statement.setString(3, passwordHash);
            statement.setString(4, displayName);
            statement.setString(5, role.code());
            statement.setString(6, createdAt);
            statement.executeUpdate();
            return new AppUser(
                    id,
                    username,
                    passwordHash,
                    displayName,
                    role,
                    true,
                    Instant.parse(createdAt),
                    null);
        } catch (Exception e) {
            throw new AuthStoreException("创建账号失败：" + e.getMessage(), e);
        }
    }

    /** 登录成功后更新最近登录时间。 */
    public void markLogin(String id) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE app_user SET last_login_at = ? WHERE id = ?")) {
            statement.setString(1, Instant.now().toString());
            statement.setString(2, id);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("更新登录时间失败：" + e.getMessage(), e);
        }
    }

    /** 修改密码。 */
    public void updatePassword(String id, String passwordHash) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE app_user SET password_hash = ? WHERE id = ?")) {
            statement.setString(1, passwordHash);
            statement.setString(2, id);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("修改密码失败：" + e.getMessage(), e);
        }
    }

    /** 启用/停用账号。 */
    public void setEnabled(String id, boolean enabled) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE app_user SET enabled = ? WHERE id = ?")) {
            statement.setInt(1, enabled ? 1 : 0);
            statement.setString(2, id);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("更新账号状态失败：" + e.getMessage(), e);
        }
    }

    private Optional<AppUser> queryOne(String sql, String parameter) {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, parameter);
            try (var result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (Exception e) {
            throw new AuthStoreException("读取账号失败：" + e.getMessage(), e);
        }
    }

    private static AppUser map(java.sql.ResultSet result) throws java.sql.SQLException {
        String lastLoginAt = result.getString("last_login_at");
        return new AppUser(
                result.getString("id"),
                result.getString("username"),
                result.getString("password_hash"),
                result.getString("display_name"),
                UserRole.fromCode(result.getString("role")),
                result.getInt("enabled") == 1,
                Instant.parse(result.getString("created_at")),
                lastLoginAt == null ? null : Instant.parse(lastLoginAt));
    }
}
