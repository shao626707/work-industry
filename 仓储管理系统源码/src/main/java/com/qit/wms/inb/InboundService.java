package com.qit.wms.inb;

import com.qit.wms.common.BizException;
import com.qit.wms.common.IdGen;
import com.qit.wms.common.OrderStateMachine;
import com.qit.wms.common.UserContext;
import com.qit.wms.inv.StockService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M-02 入库管理：入库单创建、收货登记、上架推荐与上架过账、撤销。 */
@Service
public class InboundService {

    private static final DateTimeFormatter BATCH_DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final JdbcTemplate jdbc;
    private final IdGen idGen;
    private final StockService stockService;
    private final PutawayStrategy putawayStrategy;

    public InboundService(JdbcTemplate jdbc, IdGen idGen, StockService stockService,
                          PutawayStrategy putawayStrategy) {
        this.jdbc = jdbc;
        this.idGen = idGen;
        this.stockService = stockService;
        this.putawayStrategy = putawayStrategy;
    }

    public List<Map<String, Object>> list(String status, String keyword) {
        StringBuilder sql = new StringBuilder(
                "SELECT o.id, o.order_no, o.order_type, o.status, o.creator, o.created_at, o.updated_at, "
                        + "p.name AS partner_name, COUNT(i.id) AS item_count, COALESCE(SUM(i.actual_qty), 0) AS total_qty "
                        + "FROM inbound_order o LEFT JOIN partner p ON p.id = o.partner_id "
                        + "LEFT JOIN order_item i ON i.order_type = 'IN' AND i.order_id = o.id WHERE 1 = 1 ");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append("AND o.status = ? ");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append("AND (o.order_no LIKE ? OR p.name LIKE ?) ");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append("GROUP BY o.id ORDER BY o.id DESC");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> detail(long id) {
        List<Map<String, Object>> orders = jdbc.queryForList(
                "SELECT o.*, p.name AS partner_name FROM inbound_order o "
                        + "LEFT JOIN partner p ON p.id = o.partner_id WHERE o.id = ?", id);
        if (orders.isEmpty()) {
            throw BizException.notFound("入库单不存在");
        }
        Map<String, Object> order = new LinkedHashMap<>(orders.get(0));
        order.put("items", jdbc.queryForList(
                "SELECT i.*, s.sku_code, s.name AS sku_name, s.unit, l.code AS location_code "
                        + "FROM order_item i JOIN sku s ON s.id = i.sku_id "
                        + "LEFT JOIN location l ON l.id = i.location_id "
                        + "WHERE i.order_type = 'IN' AND i.order_id = ? ORDER BY i.line_no", id));
        return order;
    }

    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> create(Map<String, Object> body) {
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.getOrDefault("items", List.of());
        if (items.isEmpty()) {
            throw BizException.param("入库单至少需要一行商品明细");
        }
        String orderNo = idGen.nextOrderNo("IN", "inbound_order", "order_no");
        Object partnerId = body.get("partnerId");
        jdbc.update("INSERT INTO inbound_order (order_no, order_type, status, partner_id, warehouse_id, "
                        + "expect_arrive_time, creator, remark) VALUES (?, ?, 'DRAFT', ?, 1, ?, ?, ?)",
                orderNo, text(body.getOrDefault("orderType", "PURCHASE")),
                partnerId == null || String.valueOf(partnerId).isBlank() ? null : ((Number) partnerId).longValue(),
                text(body.getOrDefault("expectArriveTime", LocalDate.now() + " 00:00:00")),
                UserContext.username(), text(body.get("remark")));
        long orderId = jdbc.queryForObject("SELECT id FROM inbound_order WHERE order_no = ?", Long.class, orderNo);
        int line = 1;
        for (Map<String, Object> item : items) {
            long skuId = ((Number) item.get("skuId")).longValue();
            int planQty = ((Number) item.get("planQty")).intValue();
            if (planQty <= 0) {
                throw BizException.param("第 " + line + " 行计划数量必须大于 0");
            }
            Integer skuExists = jdbc.queryForObject("SELECT COUNT(*) FROM sku WHERE id = ?", Integer.class, skuId);
            if (skuExists == null || skuExists == 0) {
                throw BizException.notFound("第 " + line + " 行商品不存在");
            }
            jdbc.update("INSERT INTO order_item (order_type, order_id, line_no, sku_id, plan_qty) "
                    + "VALUES ('IN', ?, ?, ?, ?)", orderId, line++, skuId, planQty);
        }
        return Map.of("id", orderId, "orderNo", orderNo, "status", "DRAFT");
    }

    /**
     * 收货登记：校验实收数量，写入批次，生成待上架任务；单据状态 DRAFT → RECEIVED。
     */
    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> receive(long id, Map<String, Object> body) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String orderNo = String.valueOf(order.get("order_no"));
        OrderStateMachine.check(OrderStateMachine.INBOUND, status, "RECEIVED", orderNo);

        List<Map<String, Object>> items = (List<Map<String, Object>>) body.getOrDefault("items", List.of());
        if (items.isEmpty()) {
            throw BizException.param("请填写实收数量");
        }
        String defaultBatch = "B" + LocalDate.now().format(BATCH_DAY);
        int taskCount = 0;
        for (Map<String, Object> req : items) {
            long itemId = ((Number) req.get("itemId")).longValue();
            int actualQty = ((Number) req.get("actualQty")).intValue();
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT * FROM order_item WHERE id = ? AND order_type = 'IN'", itemId);
            if (rows.isEmpty()) {
                throw BizException.notFound("入库明细 " + itemId + " 不存在");
            }
            Map<String, Object> row = rows.get(0);
            int planQty = ((Number) row.get("plan_qty")).intValue();
            if (actualQty <= 0) {
                throw BizException.param("实收数量必须大于 0");
            }
            if (actualQty > planQty) {
                throw BizException.param("实收数量不能超过计划数量：计划 " + planQty + "，实收 " + actualQty);
            }
            String batchNo = text(req.get("batchNo"));
            if (batchNo.isBlank()) {
                batchNo = defaultBatch;
            }
            jdbc.update("UPDATE order_item SET actual_qty = ?, batch_no = ?, item_status = 'WAIT' WHERE id = ?",
                    actualQty, batchNo, itemId);

            long skuId = ((Number) row.get("sku_id")).longValue();
            Map<String, Object> suggestion = putawayStrategy.suggest(skuId, actualQty);
            String taskNo = idGen.nextOrderNo("TK", "task", "task_no");
            jdbc.update("INSERT INTO task (task_no, task_type, source_order_no, item_id, sku_id, to_location_id, "
                            + "qty, status, batch_no) VALUES (?, 'PUTAWAY', ?, ?, ?, ?, ?, 'PENDING', ?)",
                    taskNo, orderNo, itemId, skuId, suggestion.get("locationId"), actualQty, batchNo);
            taskCount++;
        }
        jdbc.update("UPDATE inbound_order SET status = 'RECEIVED', updated_at = NOW() WHERE id = ?", id);
        return Map.of("orderNo", orderNo, "status", "RECEIVED", "taskCount", taskCount);
    }

    public List<Map<String, Object>> suggestion(long id) {
        Map<String, Object> order = detail(id);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) order.get("items");
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> item : items) {
            int qty = ((Number) item.get("actual_qty")).intValue();
            if (qty <= 0) {
                continue;
            }
            Map<String, Object> sug = putawayStrategy.suggest(((Number) item.get("sku_id")).longValue(), qty);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", item.get("id"));
            row.put("skuId", item.get("sku_id"));
            row.put("skuCode", item.get("sku_code"));
            row.put("skuName", item.get("sku_name"));
            row.put("qty", qty);
            row.put("batchNo", item.get("batch_no"));
            row.putAll(sug);
            result.add(row);
        }
        return result;
    }

    /**
     * 上架过账：按库位写入库存，生成入库事务流水；全部明细完成后单据状态 → POSTED。
     */
    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> putaway(long id, Map<String, Object> body) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String orderNo = String.valueOf(order.get("order_no"));
        OrderStateMachine.check(OrderStateMachine.INBOUND, status, "POSTED", orderNo);
        String operator = UserContext.username();

        List<Map<String, Object>> reqItems = (List<Map<String, Object>>) body.getOrDefault("items", List.of());
        if (reqItems.isEmpty()) {
            reqItems = suggestion(id);
        }
        List<Map<String, Object>> posted = new ArrayList<>();
        for (Map<String, Object> req : reqItems) {
            long itemId = ((Number) req.get("itemId")).longValue();
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT * FROM order_item WHERE id = ? AND order_type = 'IN'", itemId);
            if (rows.isEmpty()) {
                throw BizException.notFound("入库明细 " + itemId + " 不存在");
            }
            Map<String, Object> item = rows.get(0);
            if ("DONE".equals(item.get("item_status"))) {
                continue;
            }
            int qty = ((Number) item.get("actual_qty")).intValue();
            if (qty <= 0) {
                throw BizException.param("明细 " + itemId + " 尚未收货，不能上架");
            }
            long locationId = ((Number) req.get("locationId")).longValue();
            String batchNo = String.valueOf(item.get("batch_no"));
            Map<String, Object> result = stockService.post("INBOUND", ((Number) item.get("sku_id")).longValue(),
                    locationId, batchNo, qty, orderNo, operator);
            jdbc.update("UPDATE order_item SET location_id = ?, item_status = 'DONE' WHERE id = ?", locationId, itemId);
            jdbc.update("UPDATE task SET status = 'DONE', to_location_id = ?, finished_at = NOW(), assignee = ? "
                    + "WHERE item_id = ? AND task_type = 'PUTAWAY' AND status <> 'DONE'", locationId, operator, itemId);
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("itemId", itemId);
            line.put("locationCode", stockService.locationCode(locationId));
            line.put("qty", qty);
            line.put("txnNo", result.get("txnNo"));
            posted.add(line);
        }
        Integer remain = jdbc.queryForObject(
                "SELECT COUNT(*) FROM order_item WHERE order_type = 'IN' AND order_id = ? AND item_status <> 'DONE'",
                Integer.class, id);
        if (remain == null || remain == 0) {
            jdbc.update("UPDATE inbound_order SET status = 'POSTED', updated_at = NOW() WHERE id = ?", id);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("orderNo", orderNo);
        out.put("postedLines", posted);
        out.put("status", remain == null || remain == 0 ? "POSTED" : "RECEIVED");
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> cancel(long id) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String orderNo = String.valueOf(order.get("order_no"));
        OrderStateMachine.check(OrderStateMachine.INBOUND, status, "CANCELLED", orderNo);
        jdbc.update("UPDATE inbound_order SET status = 'CANCELLED', updated_at = NOW() WHERE id = ?", id);
        jdbc.update("UPDATE task SET status = 'CANCELLED' WHERE source_order_no = ? AND status IN ('PENDING','ASSIGNED')",
                orderNo);
        return Map.of("orderNo", orderNo, "status", "CANCELLED");
    }

    /**
     * 校验入库单是否存在，供外部（如系统集成演示）调用。
     */
    public boolean exists(String orderNo) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM inbound_order WHERE order_no = ?",
                Integer.class, orderNo);
        return count != null && count > 0;
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
