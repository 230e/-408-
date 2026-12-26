package com.kymath.dto.attempt;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * 作答请求，契约见 API §3.5.1 / §3.5.2。
 * correct / verified 不接受客户端传入；user_id 一律来自 JWT。
 */
public record AttemptRequest(
        @NotNull(message = "questionId 不能为空") Long questionId,
        String answer,
        @NotNull(message = "costMs 不能为空") @Min(value = 0, message = "costMs 不能为负") Integer costMs,
        Integer selfRating,
        List<StepResultRequest> stepResults,
        Integer stuckStepNo,
        String uploadRef,
        @NotNull(message = "entryPoint 不能为空")
        @Pattern(regexp = "PRACTICE|KP_TREE|WRONG_BOOK|PLAN|CHAT", message = "entryPoint 取值非法")
        String entryPoint) {
}
