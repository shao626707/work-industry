package com.qit.wms.adm;

import com.qit.wms.common.ApiResponse;
import com.qit.wms.common.RequireRole;
import com.qit.wms.common.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** M-07 系统管理：认证、用户、角色与操作日志。 */
@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final UserService userService;
    private final LogService logService;

    public AuthController(UserService userService, LogService logService) {
        this.userService = userService;
        this.logService = logService;
    }

    @PostMapping("/auth/login")
    public ApiResponse<Map<String, Object>> login(@RequestBody Map<String, Object> body) {
        Map<String, Object> result = userService.login(
                String.valueOf(body.get("username")), String.valueOf(body.get("password")));
        logService.write(String.valueOf(body.get("username")), "用户登录", "登录页", "登录成功", "127.0.0.1");
        return ApiResponse.ok(result);
    }

    @GetMapping("/auth/me")
    public ApiResponse<Map<String, Object>> me() {
        var user = UserContext.get();
        return ApiResponse.ok(Map.of("username", user.getUsername(), "roles", user.getRoles(),
                "menus", userService.menusOf(user.getRoles())));
    }

    @GetMapping("/users")
    @RequireRole({"ROLE_ADMIN"})
    public ApiResponse<List<Map<String, Object>>> users(@RequestParam(required = false) String keyword) {
        return ApiResponse.ok(userService.listUsers(keyword));
    }

    @PostMapping("/users")
    @RequireRole({"ROLE_ADMIN"})
    @LogOp("新增用户")
    public ApiResponse<Map<String, Object>> createUser(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(userService.createUser(body));
    }

    @PostMapping("/users/{id}/status")
    @RequireRole({"ROLE_ADMIN"})
    @LogOp("启用停用用户")
    public ApiResponse<Void> toggle(@PathVariable long id, @RequestBody Map<String, Object> body) {
        userService.toggleUser(id, ((Number) body.getOrDefault("status", 1)).intValue());
        return ApiResponse.ok();
    }

    @GetMapping("/roles")
    public ApiResponse<List<Map<String, Object>>> roles() {
        return ApiResponse.ok(userService.listRoles());
    }

    @GetMapping("/logs")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    public ApiResponse<List<Map<String, Object>>> logs(@RequestParam(required = false) String username,
                                                       @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(logService.list(username, limit));
    }
}
