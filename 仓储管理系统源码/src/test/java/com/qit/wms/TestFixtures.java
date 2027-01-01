package com.qit.wms;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;

/** 单元测试数据构造工具：为每个用例创建独立的商品、库位，避免相互干扰。 */
public final class TestFixtures {

    private static int seq = 0;

    private TestFixtures() {
    }

    private static synchronized int next() {
        return ++seq + (int) (System.nanoTime() % 1000) * 1000;
    }

    public static long createSku(JdbcTemplate jdbc, String category) {
        String code = "TSKU" + next();
        KeyHolder holder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO sku (sku_code, name, spec, category, unit, shelf_life_days, safety_stock, status) "
                            + "VALUES (?, ?, '测试规格', ?, '个', 0, 10, 1)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, code);
            ps.setString(2, "测试商品" + code);
            ps.setString(3, category);
            return ps;
        }, holder);
        return holder.getKey().longValue();
    }

    public static long createZone(JdbcTemplate jdbc, int priority) {
        String code = "TZ" + next();
        KeyHolder holder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO zone (warehouse_id, code, name, zone_type, capacity, priority) "
                            + "VALUES (1, ?, ?, 'STORAGE', 1000, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, code);
            ps.setString(2, "测试库区" + code);
            ps.setInt(3, priority);
            return ps;
        }, holder);
        return holder.getKey().longValue();
    }

    public static long createLocation(JdbcTemplate jdbc, long zoneId, int capacity) {
        String code = "TL" + next();
        KeyHolder holder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO location (zone_id, code, row_no, layer_no, capacity, status) VALUES (?, ?, 1, 1, ?, 1)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, zoneId);
            ps.setString(2, code);
            ps.setInt(3, capacity);
            return ps;
        }, holder);
        return holder.getKey().longValue();
    }

    public static long createLocation(JdbcTemplate jdbc) {
        return createLocation(jdbc, createZone(jdbc, 10), 200);
    }

    public static int qtyOf(JdbcTemplate jdbc, long locationId, long skuId, String batchNo) {
        Integer qty = jdbc.queryForObject("SELECT COALESCE(SUM(qty), 0) FROM stock WHERE location_id = ? "
                + "AND sku_id = ? AND batch_no = ?", Integer.class, locationId, skuId, batchNo);
        return qty == null ? 0 : qty;
    }

    public static int countTxn(JdbcTemplate jdbc, String bizOrderNo) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM stock_transaction WHERE biz_order_no = ?", Integer.class, bizOrderNo);
        return count == null ? 0 : count;
    }

    public static String uniqueOrderNo(String prefix) {
        return prefix + System.currentTimeMillis() + (int) (Math.random() * 100);
    }
}
