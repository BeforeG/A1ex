package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.auth.CurrentUser;
import io.github.beforeg.a1ex.app.auth.ForbiddenException;
import io.github.beforeg.a1ex.app.auth.UserAdminService;
import io.github.beforeg.a1ex.infra.auth.AppUser;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理员接口：用户列表、启用/停用、重置密码。 */
@RestController
@RequestMapping("/api/admin/users")
public class AdminController {

    private final UserAdminService admin;

    public AdminController(UserAdminService admin) {
        this.admin = admin;
    }

    /** 全部账号。 */
    @GetMapping
    public List<UserSummary> list(@RequestAttribute(CurrentUser.ATTRIBUTE) CurrentUser actor) {
        requireAdmin(actor);
        return admin.list().stream().map(UserSummary::of).toList();
    }

    /** 启用/停用某个账号。 */
    @PatchMapping("/{id}/enabled")
    public UserSummary setEnabled(
            @PathVariable("id") String id,
            @RequestBody EnabledRequest request,
            @RequestAttribute(CurrentUser.ATTRIBUTE) CurrentUser actor) {
        requireAdmin(actor);
        return UserSummary.of(admin.setEnabled(actor.id(), id, request.enabled()));
    }

    /** 重置某个账号的密码（该账号需要重新登录）。 */
    @PostMapping("/{id}/password")
    public Map<String, Boolean> resetPassword(
            @PathVariable("id") String id,
            @RequestBody ResetPasswordRequest request,
            @RequestAttribute(CurrentUser.ATTRIBUTE) CurrentUser actor) {
        requireAdmin(actor);
        admin.resetPassword(id, request.newPassword());
        return Map.of("changed", true);
    }

    private static void requireAdmin(CurrentUser user) {
        if (!user.admin()) {
            throw new ForbiddenException("需要管理员权限");
        }
    }

    /**
     * 账号摘要。
     *
     * @param id 账号 id
     * @param username 登录名
     * @param displayName 显示名
     * @param role admin / user
     * @param enabled 是否启用
     * @param createdAt 创建时间
     * @param lastLoginAt 最近登录时间，可能为空
     */
    public record UserSummary(
            String id,
            String username,
            String displayName,
            String role,
            boolean enabled,
            String createdAt,
            String lastLoginAt) {

        static UserSummary of(AppUser user) {
            return new UserSummary(
                    user.id(),
                    user.username(),
                    user.displayName(),
                    user.role().code(),
                    user.enabled(),
                    user.createdAt().toString(),
                    user.lastLoginAt() == null ? null : user.lastLoginAt().toString());
        }
    }

    /**
     * 启用/停用请求。
     *
     * @param enabled 目标状态
     */
    public record EnabledRequest(boolean enabled) {}

    /**
     * 重置密码请求。
     *
     * @param newPassword 新密码
     */
    public record ResetPasswordRequest(String newPassword) {}
}
