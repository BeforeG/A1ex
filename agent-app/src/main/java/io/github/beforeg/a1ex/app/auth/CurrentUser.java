package io.github.beforeg.a1ex.app.auth;

import io.github.beforeg.a1ex.infra.auth.AppUser;
import io.github.beforeg.a1ex.infra.auth.UserRole;

/**
 * 当前请求的登录用户，由 {@code SessionAuthFilter} 放进 request attribute。
 *
 * @param id 账号 id
 * @param username 登录名
 * @param displayName 显示名
 * @param role 角色
 */
public record CurrentUser(String id, String username, String displayName, UserRole role) {

    /** request attribute 的名字。 */
    public static final String ATTRIBUTE = "a1ex.currentUser";

    /** 从账号实体构造。 */
    public static CurrentUser of(AppUser user) {
        return new CurrentUser(user.id(), user.username(), user.displayName(), user.role());
    }

    /** 是否管理员。 */
    public boolean admin() {
        return role == UserRole.ADMIN;
    }

    /** 给界面显示的名字。 */
    public String display() {
        return displayName == null || displayName.isBlank() ? username : displayName;
    }
}
