package io.github.beforeg.a1ex.infra.auth;

import java.time.Instant;

/**
 * 一个本地账号。
 *
 * @param id 账号 id
 * @param username 登录名（已规范化为小写）
 * @param passwordHash 密码哈希（PBKDF2，带盐）
 * @param displayName 显示名，可为 {@code null}
 * @param role 角色
 * @param enabled 是否启用
 * @param createdAt 创建时间
 * @param lastLoginAt 最近登录时间，可为 {@code null}
 */
public record AppUser(
        String id,
        String username,
        String passwordHash,
        String displayName,
        UserRole role,
        boolean enabled,
        Instant createdAt,
        Instant lastLoginAt) {}
