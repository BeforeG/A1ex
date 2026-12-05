package io.github.beforeg.a1ex.infra.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** {@code user_session} 表的读写。 */
public final class UserSessionRepository {

    private final DataSource dataSource;

    public UserSessionRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 新建会话。
     *
     * @param userId 账号 id
     * @param tokenHash 会话 token 的摘要
     * @param expiresAt 过期时间
     */
    public void create(String userId, String tokenHash, Instant expiresAt) {
        String now = Instant.now().toString();
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "INSERT INTO user_session (id, user_id, token_hash, created_at,"
                                        + " expires_at, last_seen_at) VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, UUID.randomUUID().toString());
            statement.setString(2, userId);
            statement.setString(3, tokenHash);
            statement.setString(4, now);
            statement.setString(5, expiresAt.toString());
            statement.setString(6, now);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("创建会话失败：" + e.getMessage(), e);
        }
    }

    /** 按 token 摘要查未过期会话。 */
    public Optional<StoredSession> findValid(String tokenHash, Instant now) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "SELECT id, user_id, expires_at FROM user_session"
                                        + " WHERE token_hash = ? AND expires_at > ?")) {
            statement.setString(1, tokenHash);
            statement.setString(2, now.toString());
            try (var result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }
                return Optional.of(
                        new StoredSession(
                                result.getString("id"),
                                result.getString("user_id"),
                                Instant.parse(result.getString("expires_at"))));
            }
        } catch (Exception e) {
            throw new AuthStoreException("读取会话失败：" + e.getMessage(), e);
        }
    }

    /** 滑动续期：更新 last_seen 与过期时间。 */
    public void touch(String sessionId, Instant expiresAt) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "UPDATE user_session SET last_seen_at = ?, expires_at = ?"
                                        + " WHERE id = ?")) {
            statement.setString(1, Instant.now().toString());
            statement.setString(2, expiresAt.toString());
            statement.setString(3, sessionId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("续期会话失败：" + e.getMessage(), e);
        }
    }

    /** 删除一个会话（登出）。 */
    public void delete(String sessionId) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement("DELETE FROM user_session WHERE id = ?")) {
            statement.setString(1, sessionId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("删除会话失败：" + e.getMessage(), e);
        }
    }

    /** 按 token 摘要删会话（登出时只知道 Cookie，不需要先查）。 */
    public void deleteByTokenHash(String tokenHash) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "DELETE FROM user_session WHERE token_hash = ?")) {
            statement.setString(1, tokenHash);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("删除会话失败：" + e.getMessage(), e);
        }
    }

    /** 删除某个账号的全部会话（改密码/停用时踢下线）。 */
    public void deleteByUser(String userId) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement("DELETE FROM user_session WHERE user_id = ?")) {
            statement.setString(1, userId);
            statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("清理会话失败：" + e.getMessage(), e);
        }
    }

    /** 清理过期会话。 */
    public int deleteExpired(Instant now) {
        try (var connection = dataSource.getConnection();
                var statement =
                        connection.prepareStatement(
                                "DELETE FROM user_session WHERE expires_at <= ?")) {
            statement.setString(1, now.toString());
            return statement.executeUpdate();
        } catch (Exception e) {
            throw new AuthStoreException("清理会话失败：" + e.getMessage(), e);
        }
    }

    /**
     * 会话查询结果。
     *
     * @param id 会话 id
     * @param userId 账号 id
     * @param expiresAt 过期时间
     */
    public record StoredSession(String id, String userId, Instant expiresAt) {}
}
