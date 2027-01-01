package com.qit.wms.inv;

import com.qit.wms.common.BizException;
import com.qit.wms.common.IdGen;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M-04 库存管理：库存过账、查询、移位与调整。
 *
 * <p>库存过账是全系统唯一允许修改库存数量的入口，所有单据（入库、出库、盘点差异、移位）
 * 都必须调用 {@link #post}。过账采用“乐观锁（version）+ 冲突退避重试 5 次”控制并发，
 * 并在同一事务内写入库存事务流水，保证库存与流水同时成功或同时回滚。</p>
 */
@Service
public class StockService {

    private static final int MAX_RETRY = 5;
    private static final long DEFAULT_WAREHOUSE = 1L;

    private final JdbcTemplate jdbc;
    private final IdGen idGen;

    public StockService(JdbcTemplate jdbc, IdGen idGen) {
        this.jdbc = jdbc;
        this.idGen = idGen;
    }

    /**
     * 库存过账。
     *
     * @param txnType    事务类型：INBOUND / OUTBOUND / MOVE / ADJUST
     * @param delta      变动数量，正数增加、负数减少
     * @param bizOrderNo 来源单据号，用于回溯
     * @return 过账后的库存数量与事务号
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> post(String txnType, long skuId, long locationId, String batchNo,
                                    int delta, String bizOrderNo, String operator) {
        if (delta == 0) {
            return Map.of("changed", 0);
        }
        if (batchNo == null || batchNo.isBlank()) {
            throw BizException.param("批次号不能为空");
        }
        for (int attempt = 1; attempt <= MAX_RETRY; attempt++) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, qty, version FROM stock WHERE location_id = ? AND sku_id = ? AND batch_no = ?",
                    locationId, skuId, batchNo);
            if (rows.isEmpty()) {
                if (delta < 0) {
                    throw BizException.stockShort("库位 " + locationCode(locationId) + " 上没有该商品批次 "
                            + batchNo + " 的库存，可用数量 0");
                }
                try {
                    jdbc.update("INSERT INTO stock (warehouse_id, location_id, sku_id, batch_no, qty, frozen_qty, version) "
                                    + "VALUES (?, ?, ?, ?, ?, 0, 1)",
                            DEFAULT_WAREHOUSE, locationId, skuId, batchNo, delta);
                    String txnNo = writeTxn(txnType, skuId, locationId, batchNo, delta, 0, delta, bizOrderNo, operator);
                    return result(0, delta, txnNo);
                } catch (DuplicateKeyException e) {
                    backoff(attempt);
                    continue;
                }
            }
            long stockId = ((Number) rows.get(0).get("id")).longValue();
            int before = ((Number) rows.get(0).get("qty")).intValue();
            int version = ((Number) rows.get(0).get("version")).intValue();
            int after = before + delta;
            if (after < 0) {
                throw BizException.stockShort("商品库存不足：库位 " + locationCode(locationId)
                        + " 批次 " + batchNo + " 当前可用 " + before + "，本次需要 " + (-delta));
            }
            int updated = jdbc.update(
                    "UPDATE stock SET qty = ?, version = version + 1, updated_at = NOW() WHERE id = ? AND version = ?",
                    after, stockId, version);
            if (updated == 0) {
                backoff(attempt);
                continue;
            }
            String txnNo = writeTxn(txnType, skuId, locationId, batchNo, delta, before, after, bizOrderNo, operator);
            return result(before, after, txnNo);
        }
        throw BizException.stateConflict("库存并发冲突，重试 " + MAX_RETRY + " 次仍未成功，请稍后重试");
    }

    /** 冲突退避：随机等待 5~25ms，错开并发线程的重试时刻，避免“同时重试再次冲突”。 */
    private void backoff(int attempt) {
        try {
            Thread.sleep(5L + (long) (Math.random() * 20));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Map<String, Object> result(int before, int after, String txnNo) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("beforeQty", before);
        map.put("afterQty", after);
        map.put("txnNo", txnNo);
        return map;
    }

    private String writeTxn(String txnType, long skuId, long locationId, String batchNo, int delta,
                            int before, int after, String bizOrderNo, String operator) {
        String txnNo = idGen.nextTxnNo();
        jdbc.update("INSERT INTO stock_transaction (txn_no, txn_type, sku_id, location_id, batch_no, change_qty, "
                        + "before_qty, after_qty, biz_order_no, operator) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                txnNo, txnType, skuId, locationId, batchNo, delta, before, after, bizOrderNo, operator);
        return txnNo;
    }

    public String locationCode(long locationId) {
        List<String> codes = jdbc.queryForList("SELECT code FROM location WHERE id = ?", String.class, locationId);
        return codes.isEmpty() ? ("#" + locationId) : codes.get(0);
    }

    /** 库存实时查询：按商品、库位、库区过滤，可选只看低于安全库存的商品。 */
    public List<Map<String, Object>> query(String keyword, String zoneCode, boolean belowSafety) {
        StringBuilder sql = new StringBuilder(
                "SELECT st.id, s.sku_code, s.name AS sku_name, s.category, s.unit, s.safety_stock, "
                        + "z.code AS zone_code, l.code AS location_code, st.batch_no, st.qty, st.frozen_qty, "
                        + "(st.qty - st.frozen_qty) AS available_qty, st.updated_at "
                        + "FROM stock st JOIN sku s ON s.id = st.sku_id "
                        + "JOIN location l ON l.id = st.location_id JOIN zone z ON z.id = l.zone_id WHERE st.qty > 0 ");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append("AND (s.sku_code LIKE ? OR s.name LIKE ? OR st.batch_no LIKE ?) ");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        if (zoneCode != null && !zoneCode.isBlank()) {
            sql.append("AND z.code = ? ");
            args.add(zoneCode);
        }
        if (belowSafety) {
            sql.append("AND (SELECT COALESCE(SUM(qty), 0) FROM stock WHERE sku_id = st.sku_id) < s.safety_stock ");
        }
        sql.append("ORDER BY s.sku_code, z.code, l.code");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public List<Map<String, Object>> transactions(Long skuId, String txnType, String start, String end, int limit) {
        StringBuilder sql = new StringBuilder(
                "SELECT t.id, t.txn_no, t.txn_type, s.sku_code, s.name AS sku_name, l.code AS location_code, "
                        + "t.batch_no, t.change_qty, t.before_qty, t.after_qty, t.biz_order_no, t.operator, t.created_at "
                        + "FROM stock_transaction t JOIN sku s ON s.id = t.sku_id "
                        + "JOIN location l ON l.id = t.location_id WHERE 1 = 1 ");
        List<Object> args = new ArrayList<>();
        if (skuId != null) {
            sql.append("AND t.sku_id = ? ");
            args.add(skuId);
        }
        if (txnType != null && !txnType.isBlank()) {
            sql.append("AND t.txn_type = ? ");
            args.add(txnType);
        }
        if (start != null && !start.isBlank()) {
            sql.append("AND t.created_at >= ? ");
            args.add(start + " 00:00:00");
        }
        if (end != null && !end.isBlank()) {
            sql.append("AND t.created_at <= ? ");
            args.add(end + " 23:59:59");
        }
        sql.append("ORDER BY t.id DESC LIMIT ?");
        args.add(limit);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> findStock(long stockId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT st.*, s.sku_code, l.code AS location_code FROM stock st "
                        + "JOIN sku s ON s.id = st.sku_id JOIN location l ON l.id = st.location_id WHERE st.id = ?",
                stockId);
        if (rows.isEmpty()) {
            throw BizException.notFound("库存记录不存在");
        }
        return rows.get(0);
    }

    /** 库内移位：源库位减、目标库位增，同一批次号保持不变。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> move(long stockId, long toLocationId, int qty, String operator) {
        if (qty <= 0) {
            throw BizException.param("移位数量必须大于 0");
        }
        Map<String, Object> stock = findStock(stockId);
        long locationId = ((Number) stock.get("location_id")).longValue();
        if (locationId == toLocationId) {
            throw BizException.param("目标库位与源库位相同，无需移位");
        }
        long skuId = ((Number) stock.get("sku_id")).longValue();
        String batchNo = String.valueOf(stock.get("batch_no"));
        int available = ((Number) stock.get("qty")).intValue();
        if (qty > available) {
            throw BizException.stockShort("移位数量超过现有库存，当前库存 " + available);
        }
        post("MOVE", skuId, locationId, batchNo, -qty, "MOVE-" + stockId, operator);
        post("MOVE", skuId, toLocationId, batchNo, qty, "MOVE-" + stockId, operator);
        return Map.of("skuId", skuId, "qty", qty, "toLocation", locationCode(toLocationId));
    }

    /** 库存调整：直接给定调整后数量，差异写入 ADJUST 事务并保留原因。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adjust(long stockId, int newQty, String reason, String operator) {
        if (newQty < 0) {
            throw BizException.param("调整后数量不能为负数");
        }
        Map<String, Object> stock = findStock(stockId);
        int before = ((Number) stock.get("qty")).intValue();
        int delta = newQty - before;
        if (delta == 0) {
            return Map.of("changed", 0);
        }
        Map<String, Object> posted = post("ADJUST", ((Number) stock.get("sku_id")).longValue(),
                ((Number) stock.get("location_id")).longValue(), String.valueOf(stock.get("batch_no")),
                delta, "ADJUST-" + stockId + "(" + (reason == null ? "" : reason) + ")", operator);
        return posted;
    }
}
