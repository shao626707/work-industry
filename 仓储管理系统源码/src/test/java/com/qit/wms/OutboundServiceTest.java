package com.qit.wms;

import com.qit.wms.common.BizException;
import com.qit.wms.inv.StockService;
import com.qit.wms.outb.OutboundService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-08～UT-11：出库波次（FIFO）、拣货确认与状态流转。 */
@SpringBootTest
@Transactional
class OutboundServiceTest {

    @Autowired
    private OutboundService outboundService;

    @Autowired
    private StockService stockService;

    @Autowired
    private JdbcTemplate jdbc;

    private long skuId;
    private long locOld;
    private long locNew;

    @BeforeEach
    void setUp() {
        skuId = TestFixtures.createSku(jdbc, "出库测试品类");
        locOld = TestFixtures.createLocation(jdbc);
        locNew = TestFixtures.createLocation(jdbc);
        jdbc.update("INSERT INTO stock (warehouse_id, location_id, sku_id, batch_no, qty, frozen_qty, version, updated_at) "
                + "VALUES (1, ?, ?, 'B-OLD', 50, 0, 0, '2026-11-01 09:00:00')", locOld, skuId);
        jdbc.update("INSERT INTO stock (warehouse_id, location_id, sku_id, batch_no, qty, frozen_qty, version, updated_at) "
                + "VALUES (1, ?, ?, 'B-NEW', 50, 0, 0, '2026-12-01 09:00:00')", locNew, skuId);
    }

    private long createOrder(int qty) {
        Map<String, Object> created = outboundService.create(Map.of(
                "partnerId", 5,
                "orderType", "SALE",
                "items", List.of(Map.of("skuId", skuId, "planQty", qty))));
        return ((Number) created.get("id")).longValue();
    }

    @Test
    @DisplayName("UT-08 波次生成：按批次先后（FIFO）拆分为多条拣货任务")
    void waveSplitsByFifo() {
        long orderId = createOrder(60);

        Map<String, Object> result = outboundService.wave(orderId);
        List<Map<String, Object>> allocations = (List<Map<String, Object>>) result.get("allocations");

        assertEquals(2, allocations.size(), "60 件应拆为 50 + 10 两条分配");
        assertEquals("B-OLD", allocations.get(0).get("batchNo"), "应先取较早批次 B-OLD");
        assertEquals(50, ((Number) allocations.get(0).get("qty")).intValue());
        assertEquals("B-NEW", allocations.get(1).get("batchNo"));
        assertEquals(10, ((Number) allocations.get(1).get("qty")).intValue());

        String status = jdbc.queryForObject("SELECT status FROM outbound_order WHERE id = ?", String.class, orderId);
        assertEquals("ALLOCATED", status);
    }

    @Test
    @DisplayName("UT-09 拣货确认：全部任务完成后库存扣减、单据流转为已拣货")
    void pickConfirmDeductsStock() {
        long orderId = createOrder(60);
        outboundService.wave(orderId);
        List<Map<String, Object>> tasks = jdbc.queryForList(
                "SELECT id FROM task WHERE source_order_no = (SELECT order_no FROM outbound_order WHERE id = ?) "
                        + "ORDER BY id", orderId);
        assertEquals(2, tasks.size());

        for (Map<String, Object> task : tasks) {
            outboundService.pickConfirm(((Number) task.get("id")).longValue(), 0);
        }

        assertEquals(0, TestFixtures.qtyOf(jdbc, locOld, skuId, "B-OLD"));
        assertEquals(40, TestFixtures.qtyOf(jdbc, locNew, skuId, "B-NEW"));
        assertEquals("PICKED", jdbc.queryForObject(
                "SELECT status FROM outbound_order WHERE id = ?", String.class, orderId));
    }

    @Test
    @DisplayName("UT-10 库存不足：波次生成被拒绝，单据保持草稿且不产生任务")
    void waveRejectedWhenStockShort() {
        long orderId = createOrder(999);

        BizException ex = assertThrows(BizException.class, () -> outboundService.wave(orderId));
        assertEquals(3002, ex.getCode());
        assertTrue(ex.getMessage().contains("库存不足"));
        assertEquals("DRAFT", jdbc.queryForObject(
                "SELECT status FROM outbound_order WHERE id = ?", String.class, orderId));
        Integer tasks = jdbc.queryForObject("SELECT COUNT(*) FROM task WHERE source_order_no = "
                + "(SELECT order_no FROM outbound_order WHERE id = ?)", Integer.class, orderId);
        assertEquals(0, tasks);
    }

    @Test
    @DisplayName("UT-11 状态流转：草稿单据不能直接发货，必须先经过波次与拣货")
    void shipWithoutPickRejected() {
        long orderId = createOrder(10);
        BizException ex = assertThrows(BizException.class, () -> outboundService.ship(orderId));
        assertEquals(3001, ex.getCode());
        assertTrue(ex.getMessage().contains("不允许流转"));
    }
}
