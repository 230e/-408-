package com.kymath.dto.attempt;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 大题分步自评：selfRate 三档 OK / STUCK / UNKNOWN，keyExpr 选填（verified 由服务端写回）。
 */
public record StepResultRequest(
        @NotNull(message = "seq 不能为空") Integer seq,
        @NotNull(message = "selfRate 不能为空")
        @Pattern(regexp = "OK|STUCK|UNKNOWN", message = "selfRate 仅支持 OK/STUCK/UNKNOWN")
        String selfRate,
        String keyExpr) {
}
