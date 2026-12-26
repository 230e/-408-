package com.kymath.common;

import lombok.Data;

/**
 * 统一响应包装，契约见 docs/02-API文档.md §2.1。
 */
@Data
public class Result<T> {

    private int code;
    private String message;
    private T data;
    private String traceId;

    public static <T> Result<T> ok(T data) {
        Result<T> r = new Result<>();
        r.code = ErrorCode.SUCCESS.getCode();
        r.message = ErrorCode.SUCCESS.getMessage();
        r.data = data;
        r.traceId = TraceContext.traceId();
        return r;
    }

    public static <T> Result<T> ok() {
        return ok(null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode.getMessage(), null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode, T data) {
        return fail(errorCode, errorCode.getMessage(), data);
    }

    public static <T> Result<T> fail(ErrorCode errorCode, String message, T data) {
        Result<T> r = new Result<>();
        r.code = errorCode.getCode();
        r.message = message;
        r.data = data;
        r.traceId = TraceContext.traceId();
        return r;
    }
}
