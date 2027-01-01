package com.qit.wms.outb;

import com.qit.wms.common.BizException;
import com.qit.wms.common.IdGen;
import com.qit.wms.common.OrderStateMachine;
import com.qit.wms.common.UserContext;
import com.qit.wms.inv.StockService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M-03 出库管理：出库单创建、波次生成（FIFO 分配）、拣货确认、复核打包、发货交接、撤销。 */
@Service
public class OutboundService {

    private final JdbcTemplate jdbc;
    private final IdGen idGen;
    private final StockService stockService;

    public OutboundService(JdbcTemplate jdbc, IdGen idGen, StockService stockService) {
        this.jdbc = jdbc;
        this.idGen = idGen;
        this.stockService = stockService;
    }

    public List<Map<String, Object>> list(String status, String keyword) {
        StringBuilder sql = new StringBuilder(
                "SELECT o.id, o.order_no, o.order_type, o.status, o.creator, o.created_at, p.name AS partner_name, "
                        + "COUNT(i.id) AS item_count, COALESCE(SUM(i.plan_qty), 0) AS plan_qty "
                        + "FROM outbound_order o LEFT JOIN partner p ON p.id = o.partner_id "
                        + "LEFT JOIN order_item i ON i.order_type = 'OUT' AND i.order_id = o.id WHERE 1 = 1 ");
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
                "SELECT o.*, p.name AS partner_name FROM outbound_order o "
                        + "LEFT JOIN partner p ON p.id = o.partner_id WHERE o.id = ?", id);
        if (orders.isEmpty()) {
            throw BizException.notFound("出库单不存在");
        }
        Map<String, Object> order = new LinkedHashMap<>(orders.get(0));
        order.put("items", jdbc.queryForList(
                "SELECT i.*, s.sku_code, s.name AS sku_name, s.unit, l.code AS location_code "
                        + "FROM order_item i JOIN sku s ON s.id = i.sku_id "
                        + "LEFT JOIN location l ON l.id = i.location_id "
                        + "WHERE i.order_type = 'OUT' AND i.order_id = ? ORDER BY i.line_no", id));
        order.put("tasks", jdbc.queryForList(
                "SELECT t.*, s.sku_code, l.code AS from_location_code FROM task t "
                        + "JOIN sku s ON s.id = t.sku_id LEFT JOIN location l ON l.id = t.from_location_id "
                        + "WHERE t.source_order_no = (SELECT order_no FROM outbound_order WHERE id = ?) "
                        + "AND t.task_type = 'PICK' ORDER BY t.id", id));
        return order;
    }

    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> create(Map<String, Object> body) {
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.getOrDefault("items", List.of());
        if (items.isEmpty()) {
            throw BizException.param("出库单至少需要一行商品明细");
        }
        String orderNo = idGen.nextOrderNo("OUT", "outbound_order", "order_no");
        Object partnerId = body.get("partnerId");
        jdbc.update("INSERT INTO outbound_order (order_no, order_type, status, partner_id, warehouse_id, "
                        + "require_ship_time, creator, remark) VALUES (?, ?, 'DRAFT', ?, 1, ?, ?, ?)",
                orderNo, text(body.getOrDefault("orderType", "SALE")),
                partnerId == null || String.valueOf(partnerId).isBlank() ? null : ((Number) partnerId).longValue(),
                text(body.getOrDefault("requireShipTime", LocalDate.now() + " 18:00:00")),
                UserContext.username(), text(body.get("remark")));
        long orderId = jdbc.queryForObject("SELECT id FROM outbound_order WHERE order_no = ?", Long.class, orderNo);
        int line = 1;
        for (Map<String, Object> item : items) {
            long skuId = ((Number) item.get("skuId")).longValue();
            int planQty = ((Number) item.get("planQty")).intValue();
            if (planQty <= 0) {
                throw BizException.param("第 " + line + " 行出库数量必须大于 0");
            }
            jdbc.update("INSERT INTO order_item (order_type, order_id, line_no, sku_id, plan_qty) "
                    + "VALUES ('OUT', ?, ?, ?, ?)", orderId, line++, skuId, planQty);
        }
        return Map.of("id", orderId, "orderNo", orderNo, "status", "DRAFT");
    }

    /**
     * 波次生成：按先进先出（FIFO）把每条明细分配到具体库位与批次，并生成拣货任务。
     * 出库数量超过可用库存时整单拒绝，并提示可用数量。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> wave(long id) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String orderNo = String.valueOf(order.get("order_no"));
        OrderStateMachine.check(OrderStateMachine.OUTBOUND, status, "ALLOCATED", orderNo);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = new ArrayList<>((List<Map<String, Object>>) order.get("items"));
        List<Map<String, Object>> allocations = new ArrayList<>();
        for (Map<String, Object> item : items) {
            long skuId = ((Number) item.get("sku_id")).longValue();
            int planQty = ((Number) item.get("plan_qty")).intValue();
            List<Map<String, Object>> stocks = jdbc.queryForList(
                    "SELECT st.id, st.location_id, st.batch_no, st.qty, l.code AS location_code FROM stock st "
                            + "JOIN location l ON l.id = st.location_id WHERE st.sku_id = ? AND st.qty > 0 "
                            + "ORDER BY st.updated_at, st.batch_no", skuId);
            int available = stocks.stream().mapToInt(s -> ((Number) s.get("qty")).intValue()).sum();
            if (available < planQty) {
                throw BizException.stockShort("商品 " + item.get("sku_code") + " 库存不足：可用 " + available
                        + "，本单需要 " + planQty);
            }
            int need = planQty;
            boolean first = true;
            for (Map<String, Object> stock : stocks) {
                if (need <= 0) {
                    break;
                }
                int take = Math.min(need, ((Number) stock.get("qty")).intValue());
                long taskId = createPickTask(orderNo, ((Number) item.get("id")).longValue(), skuId,
                        ((Number) stock.get("location_id")).longValue(), String.valueOf(stock.get("batch_no")), take);
                if (first) {
                    jdbc.update("UPDATE order_item SET batch_no = ?, location_id = ? WHERE id = ?",
                            stock.get("batch_no"), stock.get("location_id"), item.get("id"));
                    first = false;
                }
                Map<String, Object> alloc = new LinkedHashMap<>();
                alloc.put("skuCode", item.get("sku_code"));
                alloc.put("locationCode", stock.get("location_code"));
                alloc.put("batchNo", stock.get("batch_no"));
                alloc.put("qty", take);
                alloc.put("taskId", taskId);
                allocations.add(alloc);
                need -= take;
            }
        }
        jdbc.update("UPDATE outbound_order SET status = 'ALLOCATED', updated_at = NOW() WHERE id = ?", id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("orderNo", orderNo);
        out.put("status", "ALLOCATED");
        out.put("taskCount", allocations.size());
        out.put("allocations", allocations);
        return out;
    }

    private long createPickTask(String orderNo, long itemId, long skuId, long fromLocationId, String batchNo, int qty) {
        String taskNo = idGen.nextOrderNo("TK", "task", "task_no");
        jdbc.update("INSERT INTO task (task_no, task_type, source_order_no, item_id, sku_id, from_location_id, "
                        + "qty, status, batch_no) VALUES (?, 'PICK', ?, ?, ?, ?, ?, 'PENDING', ?)",
                taskNo, orderNo, itemId, skuId, fromLocationId, qty, batchNo);
        return jdbc.queryForObject("SELECT id FROM task WHERE task_no = ?", Long.class, taskNo);
    }

    /**
     * 拣货确认：扣减源库位库存（OUTBOUND 过账），任务置为完成；
     * 当该单据全部拣货任务完成后，单据状态 ALLOCATED → PICKED。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> pickConfirm(long taskId, int qty) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM task WHERE id = ?", taskId);
        if (rows.isEmpty()) {
            throw BizException.notFound("作业任务不存在");
        }
        Map<String, Object> task = rows.get(0);
        if (!"PICK".equals(task.get("task_type"))) {
            throw BizException.param("该任务不是拣货任务，不能执行拣货确认");
        }
        String status = String.valueOf(task.get("status"));
        if ("DONE".equals(status)) {
            throw BizException.stateConflict("任务已完成，请勿重复确认");
        }
        int taskQty = ((Number) task.get("qty")).intValue();
        int confirmQty = qty <= 0 ? taskQty : qty;
        if (confirmQty > taskQty) {
            throw BizException.param("确认数量不能大于任务数量 " + taskQty);
        }
        String operator = UserContext.username();
        String batchNo = String.valueOf(task.get("batch_no"));
        Map<String, Object> posted = stockService.post("OUTBOUND", ((Number) task.get("sku_id")).longValue(),
                ((Number) task.get("from_location_id")).longValue(), batchNo, -confirmQty,
                String.valueOf(task.get("source_order_no")), operator);
        jdbc.update("UPDATE task SET status = 'DONE', assignee = ?, finished_at = NOW() WHERE id = ?", operator, taskId);

        String orderNo = String.valueOf(task.get("source_order_no"));
        Integer remain = jdbc.queryForObject(
                "SELECT COUNT(*) FROM task WHERE source_order_no = ? AND task_type = 'PICK' AND status <> 'DONE'",
                Integer.class, orderNo);
        String orderStatus = null;
        if (remain == null || remain == 0) {
            jdbc.update("UPDATE order_item SET actual_qty = plan_qty, item_status = 'DONE' "
                    + "WHERE order_type = 'OUT' AND order_id = (SELECT id FROM outbound_order WHERE order_no = ?)", orderNo);
            jdbc.update("UPDATE outbound_order SET status = 'PICKED', updated_at = NOW() WHERE order_no = ?", orderNo);
            orderStatus = "PICKED";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("taskNo", task.get("task_no"));
        out.put("orderNo", orderNo);
        out.put("qty", confirmQty);
        out.put("txnNo", posted.get("txnNo"));
        out.put("orderStatus", orderStatus);
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> check(long id, Map<String, Object> body) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String orderNo = String.valueOf(order.get("order_no"));
        OrderStateMachine.check(OrderStateMachine.OUTBOUND, status, "CHECKED", orderNo);
        jdbc.update("UPDATE outbound_order SET status = 'CHECKED', updated_at = NOW() WHERE id = ?", id);
        return Map.of("orderNo", orderNo, "status", "CHECKED");
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> ship(long id) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String orderNo = String.valueOf(order.get("order_no"));
        OrderStateMachine.check(OrderStateMachine.OUTBOUND, status, "SHIPPED", orderNo);
        jdbc.update("UPDATE outbound_order SET status = 'SHIPPED', updated_at = NOW() WHERE id = ?", id);
        return Map.of("orderNo", orderNo, "status", "SHIPPED");
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> cancel(long id) {
        Map<String, Object> order = detail(id);
        String status = String.valueOf(order.get("status"));
        String orderNo = String.valueOf(order.get("order_no"));
        OrderStateMachine.check(OrderStateMachine.OUTBOUND, status, "CANCELLED", orderNo);
        jdbc.update("UPDATE outbound_order SET status = 'CANCELLED', updated_at = NOW() WHERE id = ?", id);
        jdbc.update("UPDATE task SET status = 'CANCELLED' WHERE source_order_no = ? AND status IN ('PENDING','ASSIGNED')",
                orderNo);
        return Map.of("orderNo", orderNo, "status", "CANCELLED");
    }

    /** 空值安全的字符串取值：null 与空白统一返回 null，便于写入可空列。 */
    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }
}
