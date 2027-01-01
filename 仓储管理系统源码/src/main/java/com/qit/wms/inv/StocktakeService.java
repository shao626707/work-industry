package com.qit.wms.inv;

import com.qit.wms.common.BizException;
import com.qit.wms.common.IdGen;
import com.qit.wms.common.OrderStateMachine;
import com.qit.wms.common.UserContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M-04 盘点作业：创建盘点单、录入实盘数量、差异确认与库存校正。 */
@Service
public class StocktakeService {

    private final JdbcTemplate jdbc;
    private final IdGen idGen;
    private final StockService stockService;

    public StocktakeService(JdbcTemplate jdbc, IdGen idGen, StockService stockService) {
        this.jdbc = jdbc;
        this.idGen = idGen;
        this.stockService = stockService;
    }

    public List<Map<String, Object>> list() {
        return jdbc.queryForList("SELECT st.*, z.name AS zone_name, "
                + "(SELECT COUNT(*) FROM stocktake_item i WHERE i.stocktake_id = st.id) AS item_count "
                + "FROM stocktake_order st LEFT JOIN zone z ON z.id = st.zone_id ORDER BY st.id DESC");
    }

    public Map<String, Object> detail(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT st.*, z.name AS zone_name FROM stocktake_order st LEFT JOIN zone z ON z.id = st.zone_id "
                        + "WHERE st.id = ?", id);
        if (rows.isEmpty()) {
            throw BizException.notFound("盘点单不存在");
        }
        Map<String, Object> order = new LinkedHashMap<>(rows.get(0));
        order.put("items", jdbc.queryForList(
                "SELECT i.*, s.sku_code, s.name AS sku_name, l.code AS location_code FROM stocktake_item i "
                        + "JOIN sku s ON s.id = i.sku_id JOIN location l ON l.id = i.location_id "
                        + "WHERE i.stocktake_id = ? ORDER BY l.code, s.sku_code", id));
        return order;
    }

    /** 创建盘点单：按库区冻结账面数量，生成盘点明细。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Long zoneId) {
        String no = idGen.nextOrderNo("ST", "stocktake_order", "stocktake_no");
        jdbc.update("INSERT INTO stocktake_order (stocktake_no, warehouse_id, zone_id, status, creator) "
                + "VALUES (?, 1, ?, 'OPEN', ?)", no, zoneId, UserContext.username());
        long id = jdbc.queryForObject("SELECT id FROM stocktake_order WHERE stocktake_no = ?", Long.class, no);
        String sql = "SELECT st.id, st.sku_id, st.location_id, st.batch_no, st.qty FROM stock st "
                + "JOIN location l ON l.id = st.location_id WHERE st.qty > 0 "
                + (zoneId == null ? "" : "AND l.zone_id = " + zoneId) + " ORDER BY l.code";
        List<Map<String, Object>> stocks = jdbc.queryForList(sql);
        for (Map<String, Object> stock : stocks) {
            jdbc.update("INSERT INTO stocktake_item (stocktake_id, stock_id, sku_id, location_id, batch_no, book_qty) "
                            + "VALUES (?, ?, ?, ?, ?, ?)",
                    id, stock.get("id"), stock.get("sku_id"), stock.get("location_id"),
                    stock.get("batch_no"), stock.get("qty"));
        }
        return Map.of("id", id, "stocktakeNo", no, "itemCount", stocks.size(), "status", "OPEN");
    }

    /** 录入实盘数量，计算差异。 */
    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> record(long id, Map<String, Object> body) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String no = String.valueOf(order.get("stocktake_no"));
        if (!"OPEN".equals(status) && !"COUNTING".equals(status)) {
            throw BizException.stateConflict("盘点单 " + no + " 已确认，不能再次录入");
        }
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.getOrDefault("items", List.of());
        if (items.isEmpty()) {
            throw BizException.param("请填写实盘数量");
        }
        int diffCount = 0;
        for (Map<String, Object> req : items) {
            long itemId = ((Number) req.get("itemId")).longValue();
            int actualQty = ((Number) req.get("actualQty")).intValue();
            if (actualQty < 0) {
                throw BizException.param("实盘数量不能为负数");
            }
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT book_qty FROM stocktake_item WHERE id = ?", itemId);
            if (rows.isEmpty()) {
                throw BizException.notFound("盘点明细 " + itemId + " 不存在");
            }
            int bookQty = ((Number) rows.get(0).get("book_qty")).intValue();
            int diff = actualQty - bookQty;
            if (diff != 0) {
                diffCount++;
            }
            jdbc.update("UPDATE stocktake_item SET actual_qty = ?, diff_qty = ?, reason = ? WHERE id = ?",
                    actualQty, diff, text(req.get("reason")), itemId);
        }
        if ("OPEN".equals(status)) {
            OrderStateMachine.check(OrderStateMachine.STOCKTAKE, "OPEN", "COUNTING", no);
            jdbc.update("UPDATE stocktake_order SET status = 'COUNTING' WHERE id = ?", id);
        }
        jdbc.update("UPDATE stocktake_order SET diff_count = (SELECT COUNT(*) FROM stocktake_item "
                + "WHERE stocktake_id = ? AND diff_qty <> 0) WHERE id = ?", id, id);
        return Map.of("stocktakeNo", no, "status", "COUNTING", "diffCount", diffCount);
    }

    /** 差异确认：按差异数量过账（盘盈增加、盘亏减少），单据置为已确认。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> confirm(long id) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String no = String.valueOf(order.get("stocktake_no"));
        OrderStateMachine.check(OrderStateMachine.STOCKTAKE, status, "CONFIRMED", no);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) order.get("items");
        Integer missing = jdbc.queryForObject("SELECT COUNT(*) FROM stocktake_item WHERE stocktake_id = ? "
                + "AND actual_qty IS NULL", Integer.class, id);
        if (missing != null && missing > 0) {
            throw BizException.stateConflict("还有 " + missing + " 条明细未录入实盘数量");
        }
        List<Map<String, Object>> adjusted = new ArrayList<>();
        for (Map<String, Object> item : items) {
            int diff = ((Number) item.get("diff_qty")).intValue();
            if (diff == 0) {
                continue;
            }
            Map<String, Object> result = stockService.post("ADJUST", ((Number) item.get("sku_id")).longValue(),
                    ((Number) item.get("location_id")).longValue(), String.valueOf(item.get("batch_no")),
                    diff, no, UserContext.username());
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("skuCode", item.get("sku_code"));
            line.put("locationCode", item.get("location_code"));
            line.put("diffQty", diff);
            line.put("txnNo", result.get("txnNo"));
            adjusted.add(line);
        }
        jdbc.update("UPDATE stocktake_order SET status = 'CONFIRMED' WHERE id = ?", id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stocktakeNo", no);
        out.put("status", "CONFIRMED");
        out.put("adjustedLines", adjusted);
        return out;
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
