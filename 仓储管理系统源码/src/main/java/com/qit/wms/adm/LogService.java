package com.qit.wms.adm;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** 操作日志服务（M-07）。 */
@Service
public class LogService {

    private final JdbcTemplate jdbc;

    public LogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void write(String username, String action, String target, String detail, String ip) {
        jdbc.update("INSERT INTO operation_log (username, action, target, detail, ip) VALUES (?, ?, ?, ?, ?)",
                username, action, target, trim(detail), ip);
    }

    public List<Map<String, Object>> list(String username, int limit) {
        String sql = "SELECT id, username, action, target, detail, ip, created_at FROM operation_log "
                + (username == null || username.isBlank() ? "" : "WHERE username = ? ")
                + "ORDER BY id DESC LIMIT ?";
        return username == null || username.isBlank()
                ? jdbc.queryForList(sql, limit)
                : jdbc.queryForList(sql, username, limit);
    }

    private String trim(String text) {
        if (text == null) {
            return null;
        }
        return text.length() > 240 ? text.substring(0, 240) : text;
    }
}
