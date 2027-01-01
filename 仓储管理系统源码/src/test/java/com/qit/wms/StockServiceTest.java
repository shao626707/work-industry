package com.qit.wms;

import com.qit.wms.common.BizException;
import com.qit.wms.inv.StockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-01～UT-05：库存过账核心逻辑。 */
@SpringBootTest
@Transactional
class StockServiceTest {

    @Autowired
    private StockService stockService;

    @Autowired
    private JdbcTemplate jdbc;

    private long skuId;
    private long locationId;
    private static final String BATCH = "BATCH-TEST-01";

    @BeforeEach
    void setUp() {
        skuId = TestFixtures.createSku(jdbc, "测试品类");
        locationId = TestFixtures.createLocation(jdbc);
    }

    @Test
    @DisplayName("UT-01 入库过账：新增库存记录、写入 INBOUND 流水，变动前后数量正确")
    void postInbound() {
        Map<String, Object> result = stockService.post("INBOUND", skuId, locationId, BATCH, 100, "TEST-IN-001", "tester");

        assertEquals(0, ((Number) result.get("beforeQty")).intValue());
        assertEquals(100, ((Number) result.get("afterQty")).intValue());
        assertEquals(100, TestFixtures.qtyOf(jdbc, locationId, skuId, BATCH));

        Map<String, Object> txn = jdbc.queryForMap(
                "SELECT txn_type, change_qty, before_qty, after_qty FROM stock_transaction WHERE txn_no = ?",
                result.get("txnNo"));
        assertEquals("INBOUND", txn.get("txn_type"));
        assertEquals(100, ((Number) txn.get("change_qty")).intValue());
        assertEquals(0, ((Number) txn.get("before_qty")).intValue());
        assertEquals(100, ((Number) txn.get("after_qty")).intValue());
    }

    @Test
    @DisplayName("UT-02 连续过账：库存累加且乐观锁版本号逐次递增")
    void postTwiceIncrementsVersion() {
        stockService.post("INBOUND", skuId, locationId, BATCH, 30, "TEST-IN-002", "tester");
        stockService.post("INBOUND", skuId, locationId, BATCH, 20, "TEST-IN-003", "tester");

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT qty, version FROM stock WHERE location_id = ? AND sku_id = ? AND batch_no = ?",
                locationId, skuId, BATCH);
        assertEquals(50, ((Number) row.get("qty")).intValue());
        assertEquals(2, ((Number) row.get("version")).intValue());
    }

    @Test
    @DisplayName("UT-03 出库数量超过库存：抛出库存不足异常并提示可用数量，库存不变")
    void postOutboundOverStock() {
        stockService.post("INBOUND", skuId, locationId, BATCH, 10, "TEST-IN-004", "tester");

        BizException ex = assertThrows(BizException.class,
                () -> stockService.post("OUTBOUND", skuId, locationId, BATCH, -15, "TEST-OUT-001", "tester"));
        assertEquals(3002, ex.getCode());
        assertTrue(ex.getMessage().contains("10"), "异常提示应包含当前可用数量");
        assertEquals(10, TestFixtures.qtyOf(jdbc, locationId, skuId, BATCH));
    }

    @Test
    @DisplayName("UT-04 出库过账到零：库存归零且写入负向流水")
    void postOutboundToZero() {
        stockService.post("INBOUND", skuId, locationId, BATCH, 25, "TEST-IN-005", "tester");
        stockService.post("OUTBOUND", skuId, locationId, BATCH, -25, "TEST-OUT-002", "tester");

        assertEquals(0, TestFixtures.qtyOf(jdbc, locationId, skuId, BATCH));
        assertEquals(1, TestFixtures.countTxn(jdbc, "TEST-OUT-002"));
        Integer after = jdbc.queryForObject("SELECT after_qty FROM stock_transaction WHERE biz_order_no = ?",
                Integer.class, "TEST-OUT-002");
        assertEquals(0, after);
    }

    @Test
    @DisplayName("UT-05 不存在的批次出库：抛出库存不足异常，不产生负库存记录")
    void postOutboundWithoutStock() {
        BizException ex = assertThrows(BizException.class,
                () -> stockService.post("OUTBOUND", skuId, locationId, "NO-SUCH-BATCH", -5, "TEST-OUT-003", "tester"));
        assertEquals(3002, ex.getCode());
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM stock WHERE batch_no = 'NO-SUCH-BATCH'",
                Integer.class);
        assertEquals(0, rows);
    }
}
