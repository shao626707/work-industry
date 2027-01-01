package com.qit.wms;

import com.qit.wms.adm.UserService;
import com.qit.wms.common.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-16～UT-17：登录认证与密码存储。 */
@SpringBootTest
@Transactional
class UserServiceTest {

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("UT-16 登录认证：正确密码签发 JWT 并返回角色与菜单，错误密码被拒绝")
    void loginWithCorrectAndWrongPassword() {
        Map<String, Object> result = userService.login("admin", "123456");
        String token = String.valueOf(result.get("token"));
        assertNotNull(token);
        assertEquals(3, token.split("\\.").length, "令牌应为 header.payload.signature 三段式");

        Map<String, Object> user = (Map<String, Object>) result.get("user");
        List<String> roles = (List<String>) user.get("roles");
        assertTrue(roles.contains("ROLE_ADMIN"));
        List<String> menus = (List<String>) user.get("menus");
        assertTrue(menus.contains("admin"), "管理员应能看到系统管理菜单");

        BizException ex = assertThrows(BizException.class, () -> userService.login("admin", "wrong-password"));
        assertEquals(2001, ex.getCode());
    }

    @Test
    @DisplayName("UT-17 密码存储：数据库仅保存 SHA-256 摘要，不保存明文")
    void passwordStoredAsSha256() {
        String stored = jdbc.queryForObject("SELECT password FROM sys_user WHERE username = 'admin'", String.class);
        assertEquals(64, stored.length(), "SHA-256 摘要长度应为 64 位十六进制");
        assertEquals(UserService.sha256("123456"), stored);
        assertNotEquals("123456", stored);
    }
}
