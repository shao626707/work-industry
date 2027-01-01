package com.qit.wms;

import com.qit.wms.inv.StockService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 单元测试 UT-20：并发过账。
 * 该用例验证乐观锁 + 重试后的并发正确性，不能包在事务里（否则其他线程看不到数据），
 * 因此执行结束后手工清理测试数据。
 */
@SpringBootTest
class StockConcurrencyTest {

    private static final int THREADS = 8;
    private static final int PER_THREAD = 10;

    @Autowired
    private StockService stockService;

    @Autowired
    private JdbcTemplate jdbc;

    private long skuId;
    private long zoneId;
    private long locationId;

    @BeforeEach
    void setUp() {
        skuId = TestFixtures.createSku(jdbc, "并发测试品类");
        zoneId = TestFixtures.createZone(jdbc, 10);
        locationId = TestFixtures.createLocation(jdbc, zoneId, 500);
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM stock_transaction WHERE sku_id = ?", skuId);
        jdbc.update("DELETE FROM stock WHERE sku_id = ?", skuId);
        jdbc.update("DELETE FROM sku WHERE id = ?", skuId);
        jdbc.update("DELETE FROM location WHERE id = ?", locationId);
        jdbc.update("DELETE FROM zone WHERE id = ?", zoneId);
    }

    @Test
    @DisplayName("UT-20 并发入库：8 线程各入库 10 件，最终库存 80 且流水 8 条无丢失更新")
    void concurrentPostIsSafe() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(THREADS);
        AtomicInteger errors = new AtomicInteger();
        List<String> failures = new ArrayList<>();

        for (int i = 1; i <= THREADS; i++) {
            final String bizNo = "CONC-IN-" + i;
            pool.submit(() -> {
                try {
                    start.await();
                    stockService.post("INBOUND", skuId, locationId, "B-CONC", PER_THREAD, bizNo, "tester");
                } catch (Exception e) {
                    errors.incrementAndGet();
                    synchronized (failures) {
                        failures.add(bizNo + " -> " + e.getMessage());
                    }
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "并发过账应在 60 秒内完成");
        pool.shutdownNow();

        assertEquals(0, errors.get(), "并发过账不应出现失败：" + failures);
        assertEquals(THREADS * PER_THREAD, TestFixtures.qtyOf(jdbc, locationId, skuId, "B-CONC"),
                "库存应等于各线程入库数量之和，不能出现丢失更新");
        Integer txnCount = jdbc.queryForObject("SELECT COUNT(*) FROM stock_transaction WHERE sku_id = ? "
                + "AND batch_no = 'B-CONC'", Integer.class, skuId);
        assertEquals(THREADS, txnCount, "每条入库都应留下一条流水");
        Integer version = jdbc.queryForObject("SELECT version FROM stock WHERE location_id = ? AND sku_id = ? "
                + "AND batch_no = 'B-CONC'", Integer.class, locationId, skuId);
        assertEquals(THREADS, version, "乐观锁版本号应随每次成功过账递增");
    }
}
