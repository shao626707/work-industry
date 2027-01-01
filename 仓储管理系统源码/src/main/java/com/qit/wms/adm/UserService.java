package com.qit.wms.adm;

import com.qit.wms.common.BizException;
import com.qit.wms.common.JwtUtil;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 用户、角色与登录服务（M-07）。 */
@Service
public class UserService {

    private final JdbcTemplate jdbc;
    private final JwtUtil jwtUtil;

    public UserService(JdbcTemplate jdbc, JwtUtil jwtUtil) {
        this.jdbc = jdbc;
        this.jwtUtil = jwtUtil;
    }

    public Map<String, Object> login(String username, String password) {
        if (username == null || password == null) {
            throw BizException.param("账号和密码不能为空");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, password, real_name, status FROM sys_user WHERE username = ?", username);
        if (rows.isEmpty()) {
            throw BizException.auth("账号或密码不正确");
        }
        Map<String, Object> user = rows.get(0);
        if (((Number) user.get("status")).intValue() != 1) {
            throw BizException.auth("该账号已停用，请联系系统管理员");
        }
        if (!sha256(password).equals(user.get("password"))) {
            throw BizException.auth("账号或密码不正确");
        }
        List<String> roles = rolesOf(((Number) user.get("id")).longValue());
        String token = jwtUtil.createToken(((Number) user.get("id")).longValue(), username, String.join(",", roles));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("user", Map.of(
                "username", user.get("username"),
                "realName", user.get("real_name"),
                "roles", roles,
                "menus", menusOf(roles)));
        return result;
    }

    public List<String> rolesOf(long userId) {
        return jdbc.queryForList(
                "SELECT r.role_code FROM sys_role r JOIN sys_user_role ur ON ur.role_id = r.id WHERE ur.user_id = ?",
                String.class, userId);
    }

    /** 按角色裁剪菜单：管理端不同角色看到的入口不同。 */
    public List<String> menusOf(List<String> roles) {
        List<String> menus = new ArrayList<>();
        menus.add("dashboard");
        if (roles.contains("ROLE_ADMIN") || roles.contains("ROLE_SUPERVISOR")) {
            menus.addAll(List.of("master", "inbound", "outbound", "stock", "task", "report"));
        } else if (roles.contains("ROLE_RECEIVER")) {
            menus.addAll(List.of("master", "inbound", "stock", "task"));
        } else if (roles.contains("ROLE_PICKER")) {
            menus.addAll(List.of("outbound", "task"));
        }
        if (roles.contains("ROLE_ADMIN")) {
            menus.add("admin");
        }
        return menus;
    }

    public List<Map<String, Object>> listUsers(String keyword) {
        String sql = "SELECT u.id, u.username, u.real_name, u.status, u.created_at, "
                + "GROUP_CONCAT(r.role_name) AS role_names "
                + "FROM sys_user u LEFT JOIN sys_user_role ur ON ur.user_id = u.id "
                + "LEFT JOIN sys_role r ON r.id = ur.role_id ";
        if (keyword == null || keyword.isBlank()) {
            return jdbc.queryForList(sql + "GROUP BY u.id ORDER BY u.id");
        }
        return jdbc.queryForList(sql + "WHERE u.username LIKE ? OR u.real_name LIKE ? GROUP BY u.id ORDER BY u.id",
                "%" + keyword + "%", "%" + keyword + "%");
    }

    public Map<String, Object> createUser(Map<String, Object> body) {
        String username = str(body.get("username"));
        String realName = str(body.get("realName"));
        String password = str(body.get("password"));
        if (username.isBlank() || realName.isBlank() || password.isBlank()) {
            throw BizException.param("账号、姓名、初始密码均不能为空");
        }
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE username = ?", Integer.class, username);
        if (exists != null && exists > 0) {
            throw BizException.param("账号 " + username + " 已存在");
        }
        jdbc.update("INSERT INTO sys_user (username, password, real_name, status) VALUES (?, ?, ?, 1)",
                username, sha256(password), realName);
        Long id = jdbc.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, username);
        List<?> roleIds = (List<?>) body.getOrDefault("roleIds", List.of());
        for (Object roleId : roleIds) {
            jdbc.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?, ?)",
                    id, ((Number) roleId).longValue());
        }
        return Map.of("id", id, "username", username);
    }

    public void toggleUser(long id, int status) {
        jdbc.update("UPDATE sys_user SET status = ? WHERE id = ?", status, id);
    }

    public List<Map<String, Object>> listRoles() {
        return jdbc.queryForList("SELECT id, role_code, role_name, data_scope, remark FROM sys_role ORDER BY id");
    }

    public static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("密码摘要计算失败", e);
        }
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
