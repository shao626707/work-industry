package com.qit.wms;

import com.qit.wms.common.BizException;
import com.qit.wms.inv.StocktakeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-12～UT-13：盘点作业与差异校正。 */
@SpringBootTest
@Transactional
class StocktakeServiceTest {

    @Autowired
    private StocktakeService stocktakeService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("UT-12 盘点差异确认：盘盈数量写入库存并生成 ADJUST 流水")
    void confirmAdjustsStock() {
        long zoneId = TestFixtures.createZone(jdbc, 50);
        long locationId = TestFixtures.createLocation(jdbc, zoneId, 300);
        long skuId = TestFixtures.createSku(jdbc, "盘点测试品类");
        jdbc.update("INSERT INTO stock (warehouse_id, location_id, sku_id, batch_no, qty, frozen_qty, version) "
                + "VALUES (1, ?, ?, 'B-ST-01', 40, 0, 0)", locationId, skuId);

        Map<String, Object> created = stocktakeService.create(zoneId);
        long stocktakeId = ((Number) created.get("id")).longValue();
        assertEquals(1, ((Number) created.get("itemCount")).intValue(), "该库区只有 1 条库存，盘点明细应为 1 条");

        Map<String, Object> detail = stocktakeService.detail(stocktakeId);
        List<Map<String, Object>> items = (List<Map<String, Object>>) detail.get("items");
        long itemId = ((Number) items.get(0).get("id")).longValue();
        assertEquals(40, ((Number) items.get(0).get("book_qty")).intValue());

        Map<String, Object> recorded = stocktakeService.record(stocktakeId, Map.of(
                "items", List.of(Map.of("itemId", itemId, "actualQty", 43, "reason", "上架多记"))));
        assertEquals(1, ((Number) recorded.get("diffCount")).intValue());

        Map<String, Object> confirmed = stocktakeService.confirm(stocktakeId);
        assertEquals("CONFIRMED", confirmed.get("status"));
        assertEquals(43, TestFixtures.qtyOf(jdbc, locationId, skuId, "B-ST-01"));

        Map<String, Object> txn = jdbc.queryForMap(
                "SELECT txn_type, change_qty, before_qty, after_qty FROM stock_transaction "
                        + "WHERE biz_order_no = ? ORDER BY id DESC LIMIT 1", created.get("stocktakeNo"));
        assertEquals("ADJUST", txn.get("txn_type"));
        assertEquals(3, ((Number) txn.get("change_qty")).intValue());
        assertEquals(40, ((Number) txn.get("before_qty")).intValue());
        assertEquals(43, ((Number) txn.get("after_qty")).intValue());
    }

    @Test
    @DisplayName("UT-13 盘点单重复确认：已确认单据不能再次确认")
    void confirmTwiceRejected() {
        long zoneId = TestFixtures.createZone(jdbc, 60);
        long locationId = TestFixtures.createLocation(jdbc, zoneId, 100);
        long skuId = TestFixtures.createSku(jdbc, "盘点测试品类2");
        jdbc.update("INSERT INTO stock (warehouse_id, location_id, sku_id, batch_no, qty, frozen_qty, version) "
                + "VALUES (1, ?, ?, 'B-ST-02', 10, 0, 0)", locationId, skuId);

        Map<String, Object> created = stocktakeService.create(zoneId);
        long stocktakeId = ((Number) created.get("id")).longValue();
        List<Map<String, Object>> items = (List<Map<String, Object>>) stocktakeService.detail(stocktakeId).get("items");
        long itemId = ((Number) items.get(0).get("id")).longValue();
        stocktakeService.record(stocktakeId, Map.of(
                "items", List.of(Map.of("itemId", itemId, "actualQty", 10))));
        stocktakeService.confirm(stocktakeId);

        BizException ex = assertThrows(BizException.class, () -> stocktakeService.confirm(stocktakeId));
        assertEquals(3001, ex.getCode());
    }
}
