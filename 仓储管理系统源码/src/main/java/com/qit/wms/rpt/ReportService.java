package com.qit.wms.rpt;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M-06 报表与看板：首页看板、收发存汇总、库存预警与周转分析。 */
@Service
public class ReportService {

    private final JdbcTemplate jdbc;

    public ReportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> dashboard() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("skuCount", one("SELECT COUNT(*) FROM sku WHERE status = 1"));
        data.put("locationCount", one("SELECT COUNT(*) FROM location WHERE status = 1"));
        data.put("stockQty", one("SELECT COALESCE(SUM(qty), 0) FROM stock"));
        data.put("todayInbound", one("SELECT COALESCE(SUM(change_qty), 0) FROM stock_transaction "
                + "WHERE txn_type = 'INBOUND' AND DATE(created_at) = CURDATE()"));
        data.put("todayOutbound", one("SELECT COALESCE(-SUM(change_qty), 0) FROM stock_transaction "
                + "WHERE txn_type = 'OUTBOUND' AND DATE(created_at) = CURDATE()"));
        data.put("pendingInbound", one("SELECT COUNT(*) FROM inbound_order WHERE status IN ('DRAFT','RECEIVED')"));
        data.put("pendingOutbound", one("SELECT COUNT(*) FROM outbound_order "
                + "WHERE status IN ('DRAFT','ALLOCATED','PICKED','CHECKED')"));
        data.put("pendingTask", one("SELECT COUNT(*) FROM task WHERE status <> 'DONE' AND status <> 'CANCELLED'"));
        data.put("warnCount", one("SELECT COUNT(*) FROM (SELECT s.id FROM sku s LEFT JOIN stock st ON st.sku_id = s.id "
                + "WHERE s.status = 1 GROUP BY s.id, s.safety_stock HAVING COALESCE(SUM(st.qty), 0) < s.safety_stock) t"));
        data.put("trend", trend());
        data.put("warnings", warnings(5));
        data.put("topStock", jdbc.queryForList(
                "SELECT s.sku_code, s.name AS sku_name, COALESCE(SUM(st.qty), 0) AS qty FROM sku s "
                        + "JOIN stock st ON st.sku_id = s.id GROUP BY s.id, s.sku_code, s.name "
                        + "ORDER BY qty DESC LIMIT 5"));
        data.put("recentOrders", jdbc.queryForList(
                "SELECT * FROM (SELECT o.order_no, '入库' AS biz_type, o.status, p.name AS partner_name, o.created_at "
                        + "FROM inbound_order o LEFT JOIN partner p ON p.id = o.partner_id "
                        + "UNION ALL SELECT o.order_no, '出库' AS biz_type, o.status, p.name, o.created_at "
                        + "FROM outbound_order o LEFT JOIN partner p ON p.id = o.partner_id) t "
                        + "ORDER BY created_at DESC LIMIT 6"));
        return data;
    }

    private List<Map<String, Object>> trend() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT DATE(created_at) AS d, "
                        + "COALESCE(SUM(CASE WHEN txn_type = 'INBOUND' THEN change_qty ELSE 0 END), 0) AS in_qty, "
                        + "COALESCE(-SUM(CASE WHEN txn_type = 'OUTBOUND' THEN change_qty ELSE 0 END), 0) AS out_qty "
                        + "FROM stock_transaction WHERE created_at >= DATE_SUB(CURDATE(), INTERVAL 6 DAY) "
                        + "GROUP BY DATE(created_at) ORDER BY d");
        Map<String, Map<String, Object>> byDay = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            byDay.put(String.valueOf(row.get("d")), row);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            String day = LocalDate.now().minusDays(i).toString();
            Map<String, Object> row = byDay.get(day);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("day", day.substring(5));
            item.put("inQty", row == null ? 0 : row.get("in_qty"));
            item.put("outQty", row == null ? 0 : row.get("out_qty"));
            result.add(item);
        }
        return result;
    }

    public List<Map<String, Object>> warnings(int limit) {
        return jdbc.queryForList(
                "SELECT s.sku_code, s.name AS sku_name, s.safety_stock, COALESCE(SUM(st.qty), 0) AS qty "
                        + "FROM sku s LEFT JOIN stock st ON st.sku_id = s.id WHERE s.status = 1 "
                        + "GROUP BY s.id, s.sku_code, s.name, s.safety_stock "
                        + "HAVING qty < s.safety_stock ORDER BY (s.safety_stock - COALESCE(SUM(st.qty), 0)) DESC LIMIT ?",
                limit);
    }

    /** 收发存汇总表：期初 + 入库 − 出库 ± 调整 = 期末。 */
    public Map<String, Object> ioSummary(String start, String end) {
        String startTs = (start == null || start.isBlank() ? LocalDate.now().minusDays(30).toString() : start) + " 00:00:00";
        String endTs = (end == null || end.isBlank() ? LocalDate.now().toString() : end) + " 23:59:59";
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT s.sku_code, s.name AS sku_name, s.unit, s.safety_stock, "
                        + "COALESCE(SUM(CASE WHEN t.created_at < ? THEN t.change_qty ELSE 0 END), 0) AS opening, "
                        + "COALESCE(SUM(CASE WHEN t.created_at >= ? AND t.created_at <= ? AND t.txn_type = 'INBOUND' "
                        + "THEN t.change_qty ELSE 0 END), 0) AS in_qty, "
                        + "COALESCE(-SUM(CASE WHEN t.created_at >= ? AND t.created_at <= ? AND t.txn_type = 'OUTBOUND' "
                        + "THEN t.change_qty ELSE 0 END), 0) AS out_qty, "
                        + "COALESCE(SUM(CASE WHEN t.created_at >= ? AND t.created_at <= ? AND t.txn_type = 'ADJUST' "
                        + "THEN t.change_qty ELSE 0 END), 0) AS adjust_qty, "
                        + "COALESCE((SELECT SUM(st.qty) FROM stock st WHERE st.sku_id = s.id), 0) AS closing "
                        + "FROM sku s LEFT JOIN stock_transaction t ON t.sku_id = s.id AND t.created_at <= ? "
                        + "GROUP BY s.id, s.sku_code, s.name, s.unit, s.safety_stock ORDER BY s.sku_code",
                startTs, startTs, endTs, startTs, endTs, startTs, endTs, endTs);
        long opening = 0, inQty = 0, outQty = 0, adjustQty = 0, closing = 0;
        for (Map<String, Object> row : rows) {
            opening += ((Number) row.get("opening")).longValue();
            inQty += ((Number) row.get("in_qty")).longValue();
            outQty += ((Number) row.get("out_qty")).longValue();
            adjustQty += ((Number) row.get("adjust_qty")).longValue();
            closing += ((Number) row.get("closing")).longValue();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("start", startTs.substring(0, 10));
        result.put("end", endTs.substring(0, 10));
        result.put("rows", rows);
        Map<String, Object> total = new LinkedHashMap<>();
        total.put("opening", opening);
        total.put("inQty", inQty);
        total.put("outQty", outQty);
        total.put("adjustQty", adjustQty);
        total.put("closing", closing);
        result.put("total", total);
        return result;
    }

    /** 周转与呆滞分析：近 N 天出库量、日均出库、可支撑天数。 */
    public List<Map<String, Object>> turnover(int days) {
        return jdbc.queryForList(
                "SELECT s.sku_code, s.name AS sku_name, "
                        + "COALESCE((SELECT SUM(qty) FROM stock WHERE sku_id = s.id), 0) AS stock_qty, "
                        + "COALESCE((SELECT -SUM(change_qty) FROM stock_transaction WHERE sku_id = s.id "
                        + "AND txn_type = 'OUTBOUND' AND created_at >= DATE_SUB(CURDATE(), INTERVAL ? DAY)), 0) AS out_qty, "
                        + "CASE WHEN COALESCE((SELECT -SUM(change_qty) FROM stock_transaction WHERE sku_id = s.id "
                        + "AND txn_type = 'OUTBOUND' AND created_at >= DATE_SUB(CURDATE(), INTERVAL ? DAY)), 0) = 0 "
                        + "THEN 9999 ELSE ROUND(COALESCE((SELECT SUM(qty) FROM stock WHERE sku_id = s.id), 0) / "
                        + "(COALESCE((SELECT -SUM(change_qty) FROM stock_transaction WHERE sku_id = s.id "
                        + "AND txn_type = 'OUTBOUND' AND created_at >= DATE_SUB(CURDATE(), INTERVAL ? DAY)), 0) / ?), 1) END "
                        + "AS cover_days "
                        + "FROM sku s WHERE s.status = 1 ORDER BY out_qty DESC",
                days, days, days, days);
    }

    private long one(String sql) {
        Number value = jdbc.queryForObject(sql, Number.class);
        return value == null ? 0 : value.longValue();
    }
}
