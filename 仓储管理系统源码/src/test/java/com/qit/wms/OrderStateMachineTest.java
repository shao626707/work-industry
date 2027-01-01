package com.qit.wms;

import com.qit.wms.common.BizException;
import com.qit.wms.common.OrderStateMachine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 单元测试 UT-14：单据状态机流转规则（不依赖 Spring 容器）。 */
class OrderStateMachineTest {

    @Test
    @DisplayName("UT-14 状态机：合法流转通过，跳步与重复过账被拒绝")
    void stateTransitionRules() {
        assertTrue(OrderStateMachine.canTransit(OrderStateMachine.INBOUND, "DRAFT", "RECEIVED"));
        assertTrue(OrderStateMachine.canTransit(OrderStateMachine.INBOUND, "RECEIVED", "POSTED"));
        assertFalse(OrderStateMachine.canTransit(OrderStateMachine.INBOUND, "DRAFT", "POSTED"));
        assertFalse(OrderStateMachine.canTransit(OrderStateMachine.INBOUND, "POSTED", "POSTED"));
        assertFalse(OrderStateMachine.canTransit(OrderStateMachine.INBOUND, "POSTED", "CANCELLED"));

        assertTrue(OrderStateMachine.canTransit(OrderStateMachine.OUTBOUND, "DRAFT", "ALLOCATED"));
        assertTrue(OrderStateMachine.canTransit(OrderStateMachine.OUTBOUND, "CHECKED", "SHIPPED"));
        assertFalse(OrderStateMachine.canTransit(OrderStateMachine.OUTBOUND, "DRAFT", "SHIPPED"));
        assertFalse(OrderStateMachine.canTransit(OrderStateMachine.OUTBOUND, "SHIPPED", "CANCELLED"));

        BizException ex = assertThrows(BizException.class,
                () -> OrderStateMachine.check(OrderStateMachine.OUTBOUND, "DRAFT", "SHIPPED", "OUT202612250009"));
        assertEquals(3001, ex.getCode());
        assertTrue(ex.getMessage().contains("OUT202612250009"));
    }
}
