package com.qit.wms;

import com.qit.wms.inv.StockService;
import com.qit.wms.rpt.ReportService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-15：报表统计口径（期初 + 入库 − 出库 ± 调整 = 期末）。 */
@SpringBootTest
@Transactional
class ReportServiceTest {

    @Autowired
    private ReportService reportService;

    @Autowired
    private StockService stockService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("UT-15 收发存汇总：单商品入库 40、出库 10，期末 30 且台账平衡")
    void ioSummaryBalanced() {
        long skuId = TestFixtures.createSku(jdbc, "报表测试品类");
        long locationId = TestFixtures.createLocation(jdbc);
        stockService.post("INBOUND", skuId, locationId, "B-RPT-01", 40, "RPT-IN-001", "tester");
        stockService.post("OUTBOUND", skuId, locationId, "B-RPT-01", -10, "RPT-OUT-001", "tester");
        String skuCode = jdbc.queryForObject("SELECT sku_code FROM sku WHERE id = ?", String.class, skuId);

        Map<String, Object> summary = reportService.ioSummary(null, null);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) summary.get("rows");
        Map<String, Object> row = rows.stream()
                .filter(r -> skuCode.equals(r.get("sku_code")))
                .findFirst().orElseThrow();

        assertEquals(0, ((Number) row.get("opening")).intValue());
        assertEquals(40, ((Number) row.get("in_qty")).intValue());
        assertEquals(10, ((Number) row.get("out_qty")).intValue());
        assertEquals(0, ((Number) row.get("adjust_qty")).intValue());
        assertEquals(30, ((Number) row.get("closing")).intValue());

        long opening = ((Number) row.get("opening")).longValue();
        long in = ((Number) row.get("in_qty")).longValue();
        long out = ((Number) row.get("out_qty")).longValue();
        long adjust = ((Number) row.get("adjust_qty")).longValue();
        long closing = ((Number) row.get("closing")).longValue();
        assertEquals(closing, opening + in - out + adjust, "期末数量必须等于 期初 + 入库 − 出库 ± 调整");
    }
}
