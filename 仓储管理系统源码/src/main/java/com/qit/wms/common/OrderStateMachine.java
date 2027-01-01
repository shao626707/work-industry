package com.qit.wms.common;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 单据状态机：显式声明允许的流转路径，任何跳步、重复过账都会被拒绝。
 * 入库单：DRAFT → RECEIVED → POSTED；DRAFT/RECEIVED 可撤销
 * 出库单：DRAFT → ALLOCATED → PICKED → CHECKED → SHIPPED；未发货前可撤销
 * 作业任务：PENDING → ASSIGNED → DONE；未完成前可取消
 * 盘点单：OPEN → COUNTING → CONFIRMED
 */
public final class OrderStateMachine {

    public static final String INBOUND = "INBOUND";
    public static final String OUTBOUND = "OUTBOUND";
    public static final String TASK = "TASK";
    public static final String STOCKTAKE = "STOCKTAKE";

    private static final Map<String, Map<String, Set<String>>> RULES = new HashMap<>();

    static {
        Map<String, Set<String>> inbound = new HashMap<>();
        inbound.put("DRAFT", Set.of("RECEIVED", "CANCELLED"));
        inbound.put("RECEIVED", Set.of("POSTED", "CANCELLED"));
        inbound.put("POSTED", Set.of());
        inbound.put("CANCELLED", Set.of());
        RULES.put(INBOUND, inbound);

        Map<String, Set<String>> outbound = new HashMap<>();
        outbound.put("DRAFT", Set.of("ALLOCATED", "CANCELLED"));
        outbound.put("ALLOCATED", Set.of("PICKED", "CANCELLED"));
        outbound.put("PICKED", Set.of("CHECKED", "CANCELLED"));
        outbound.put("CHECKED", Set.of("SHIPPED"));
        outbound.put("SHIPPED", Set.of());
        outbound.put("CANCELLED", Set.of());
        RULES.put(OUTBOUND, outbound);

        Map<String, Set<String>> task = new HashMap<>();
        task.put("PENDING", Set.of("ASSIGNED", "CANCELLED"));
        task.put("ASSIGNED", Set.of("DONE", "CANCELLED"));
        task.put("DONE", Set.of());
        task.put("CANCELLED", Set.of());
        RULES.put(TASK, task);

        Map<String, Set<String>> stocktake = new HashMap<>();
        stocktake.put("OPEN", Set.of("COUNTING"));
        stocktake.put("COUNTING", Set.of("CONFIRMED"));
        stocktake.put("CONFIRMED", Set.of());
        RULES.put(STOCKTAKE, stocktake);
    }

    private OrderStateMachine() {
    }

    public static boolean canTransit(String entity, String from, String to) {
        Map<String, Set<String>> rule = RULES.get(entity);
        if (rule == null) {
            throw new IllegalArgumentException("未知单据类型：" + entity);
        }
        return rule.getOrDefault(from, Set.of()).contains(to);
    }

    public static void check(String entity, String from, String to, String orderNo) {
        if (!canTransit(entity, from, to)) {
            throw BizException.stateConflict(
                    "单据 " + orderNo + " 当前状态为 " + from + "，不允许流转到 " + to);
        }
    }
}
