package com.qit.wms.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 业务单号生成器。
 * 规则：前缀 + yyyyMMdd + 4 位流水，例如 IN202612250001；
 * 流水号取当日已有单号的最大值加一，保证当日递增可读。
 */
@Component
public class IdGen {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final JdbcTemplate jdbc;

    public IdGen(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String nextOrderNo(String prefix, String table, String column) {
        String day = LocalDate.now().format(DAY);
        String like = prefix + day + "%";
        String max = jdbc.queryForObject(
                "SELECT COALESCE(MAX(" + column + "), '') FROM " + table + " WHERE " + column + " LIKE ?",
                String.class, like);
        int seq = 1;
        if (max != null && max.length() > prefix.length() + 8) {
            seq = Integer.parseInt(max.substring(prefix.length() + 8)) + 1;
        }
        return prefix + day + String.format("%04d", seq);
    }

    public String nextTxnNo() {
        return nextOrderNo("T", "stock_transaction", "txn_no");
    }
}
