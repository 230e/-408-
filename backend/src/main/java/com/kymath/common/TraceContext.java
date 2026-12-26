package com.kymath.common;

/**
 * 当前线程 traceId。
 */
public final class TraceContext {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TraceContext() {
    }

    public static void set(String traceId) {
        HOLDER.set(traceId);
    }

    public static String traceId() {
        String t = HOLDER.get();
        return t == null ? "" : t;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
