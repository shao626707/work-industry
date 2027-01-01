package com.qit.wms.common;

import java.util.UUID;

/** 请求链路标识，便于日志定位。 */
public final class TraceId {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TraceId() {
    }

    public static String current() {
        String id = HOLDER.get();
        if (id == null) {
            id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            HOLDER.set(id);
        }
        return id;
    }

    public static void set(String id) {
        HOLDER.set(id);
    }

    public static void clear() {
        HOLDER.remove();
    }
}
