package com.qit.wms;

import com.qit.wms.inb.PutawayStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-06～UT-07：上架库位推荐策略。 */
@SpringBootTest
@Transactional
class PutawayStrategyTest {

    @Autowired
    private PutawayStrategy strategy;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("UT-06 同品类归集：已有同品类库存的库位优先被推荐")
    void preferSameCategoryLocation() {
        String category = "归集品类" + System.nanoTime();
        long zoneId = TestFixtures.createZone(jdbc, 10);
        long locationId = TestFixtures.createLocation(jdbc, zoneId, 500);
        long existingSku = TestFixtures.createSku(jdbc, category);
        long targetSku = TestFixtures.createSku(jdbc, category);
        jdbc.update("INSERT INTO stock (warehouse_id, location_id, sku_id, batch_no, qty, frozen_qty, version) "
                + "VALUES (1, ?, ?, 'B-COL-01', 50, 0, 0)", locationId, existingSku);

        Map<String, Object> suggestion = strategy.suggest(targetSku, 30);

        assertEquals(locationId, ((Number) suggestion.get("locationId")).longValue(),
                "应优先推荐已有同品类商品的库位");
        assertEquals(Boolean.TRUE, suggestion.get("sameCategory"));
        assertEquals(Boolean.TRUE, suggestion.get("enough"));
    }

    @Test
    @DisplayName("UT-07 容量约束：同品类库位剩余容量不足时改推其他库位，并给出原因")
    void fallbackWhenCapacityNotEnough() {
        String category = "小容量品类" + System.nanoTime();
        long zoneId = TestFixtures.createZone(jdbc, 10);
        long smallLocation = TestFixtures.createLocation(jdbc, zoneId, 10);
        long existingSku = TestFixtures.createSku(jdbc, category);
        long targetSku = TestFixtures.createSku(jdbc, category);
        jdbc.update("INSERT INTO stock (warehouse_id, location_id, sku_id, batch_no, qty, frozen_qty, version) "
                + "VALUES (1, ?, ?, 'B-COL-02', 8, 0, 0)", smallLocation, existingSku);

        Map<String, Object> suggestion = strategy.suggest(targetSku, 100);

        assertNotEquals(smallLocation, ((Number) suggestion.get("locationId")).longValue(),
                "同品类库位剩余容量不足，应改推其他库位");
        assertEquals(Boolean.TRUE, suggestion.get("enough"));
        assertNotNull(suggestion.get("reason"));
    }
}
