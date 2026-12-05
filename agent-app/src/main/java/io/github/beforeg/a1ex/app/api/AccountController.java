package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.app.auth.AuthService;
import io.github.beforeg.a1ex.app.auth.CurrentUser;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 当前账号自己的操作：修改密码。 */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AuthService auth;

    public AccountController(AuthService auth) {
        this.auth = auth;
    }

    /** 修改自己的密码；成功后会退出所有会话，前端需重新登录。 */
    @PostMapping("/password")
    public Map<String, Boolean> changePassword(
            @RequestBody ChangePasswordRequest request,
            @RequestAttribute(CurrentUser.ATTRIBUTE) CurrentUser user) {
        auth.changePassword(user.id(), request.oldPassword(), request.newPassword());
        return Map.of("changed", true);
    }

    /**
     * 修改密码请求。
     *
     * @param oldPassword 原密码
     * @param newPassword 新密码
     */
    public record ChangePasswordRequest(String oldPassword, String newPassword) {}
}
