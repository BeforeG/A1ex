package io.github.beforeg.a1ex.infra.auth;

/** 账号角色：第一个注册的账号是管理员，其余是普通用户。 */
public enum UserRole {
    ADMIN("admin"),
    USER("user");

    private final String code;

    UserRole(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static UserRole fromCode(String code) {
        for (UserRole role : values()) {
            if (role.code.equals(code)) {
                return role;
            }
        }
        throw new IllegalArgumentException("未知的角色：" + code);
    }
}
