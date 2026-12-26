package com.kymath.common;

import lombok.Getter;

/**
 * 业务异常，统一由 GlobalExceptionHandler 转成 Result。
 */
@Getter
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;
    private final transient Object data;

    public BizException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
        this.data = null;
    }

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
        this.data = null;
    }

    public BizException(ErrorCode errorCode, String message, Object data) {
        super(message);
        this.errorCode = errorCode;
        this.data = data;
    }

    public static BizException of(ErrorCode errorCode) {
        return new BizException(errorCode);
    }
}
