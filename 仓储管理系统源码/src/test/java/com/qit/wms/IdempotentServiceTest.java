package com.qit.wms;

import com.qit.wms.common.BizException;
import com.qit.wms.common.IdempotentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-18～UT-19：写接口幂等控制。 */
@SpringBootTest
@Transactional
class IdempotentServiceTest {

    @Autowired
    private IdempotentService idempotentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("UT-18 重复提交：同一 requestId 只执行一次，第二次直接返回首次结果")
    void duplicateRequestReturnsFirstResult() {
        String requestId = "REQ-TEST-" + System.nanoTime();
        AtomicInteger counter = new AtomicInteger();

        Object first = idempotentService.execute(requestId, "/api/stocks/adjust", () -> {
            counter.incrementAndGet();
            return Map.of("txnNo", "T202612250001", "afterQty", 100);
        });
        Object second = idempotentService.execute(requestId, "/api/stocks/adjust", () -> {
            counter.incrementAndGet();
            return Map.of("txnNo", "T202612250002", "afterQty", 999);
        });

        assertEquals(1, counter.get(), "业务动作只应执行一次");
        assertEquals(first, second, "重复提交应返回首次执行结果");
        assertEquals("T202612250001", ((Map<String, Object>) second).get("txnNo"));
    }

    @Test
    @DisplayName("UT-19 缺少 requestId：直接拒绝，不执行业务动作")
    void missingRequestIdRejected() {
        AtomicInteger counter = new AtomicInteger();
        BizException ex = assertThrows(BizException.class,
                () -> idempotentService.execute("  ", "/api/stocks/adjust", () -> {
                    counter.incrementAndGet();
                    return Map.of();
                }));
        assertEquals(1001, ex.getCode());
        assertEquals(0, counter.get());
    }
}
