package io.github.beforeg.a1ex.app.auth;

import io.github.beforeg.a1ex.infra.auth.AppUser;
import io.github.beforeg.a1ex.infra.auth.PasswordHasher;
import io.github.beforeg.a1ex.infra.auth.UserRepository;
import io.github.beforeg.a1ex.infra.auth.UserRole;
import io.github.beforeg.a1ex.infra.auth.UserSessionRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 管理员操作用户：查看列表、启用/停用、重置密码。 */
@Service
public class UserAdminService {

    private static final Logger log = LoggerFactory.getLogger(UserAdminService.class);

    private final UserRepository users;
    private final UserSessionRepository sessions;

    public UserAdminService(UserRepository users, UserSessionRepository sessions) {
        this.users = users;
        this.sessions = sessions;
    }

    /** 全部账号。 */
    public List<AppUser> list() {
        return users.list();
    }

    /**
     * 启用/停用账号；停用会踢掉该账号所有会话。
     *
     * @param actorId 操作者（管理员）id
     * @param targetId 目标账号
     * @param enabled 是否启用
     * @return 更新后的账号
     */
    public AppUser setEnabled(String actorId, String targetId, boolean enabled) {
        AppUser target =
                users.findById(targetId).orElseThrow(() -> new IllegalArgumentException("账号不存在"));
        if (!enabled && target.id().equals(actorId)) {
            throw new IllegalArgumentException("不能停用自己的账号");
        }
        if (!enabled && target.role() == UserRole.ADMIN) {
            long enabledAdmins =
                    users.list().stream()
                            .filter(user -> user.role() == UserRole.ADMIN && user.enabled())
                            .count();
            if (enabledAdmins <= 1) {
                throw new IllegalArgumentException("至少要保留一个启用的管理员");
            }
        }
        users.setEnabled(targetId, enabled);
        if (!enabled) {
            sessions.deleteByUser(targetId);
        }
        log.info("管理员 {} {} 账号 {}", actorId, enabled ? "启用" : "停用", target.username());
        return users.findById(targetId).orElseThrow();
    }

    /**
     * 管理员重置某个账号的密码；该账号所有会话失效。
     *
     * @param targetId 目标账号
     * @param newPassword 新密码
     */
    public void resetPassword(String targetId, String newPassword) {
        AppUser target =
                users.findById(targetId).orElseThrow(() -> new IllegalArgumentException("账号不存在"));
        AuthService.validatePassword(newPassword);
        users.updatePassword(targetId, PasswordHasher.hash(newPassword));
        sessions.deleteByUser(targetId);
        log.info("管理员重置了账号 {} 的密码", target.username());
    }
}
