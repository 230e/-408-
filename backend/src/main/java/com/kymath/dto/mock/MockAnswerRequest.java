package com.kymath.dto.mock;

import jakarta.validation.constraints.NotNull;

/**
 * 模考单题暂存：answerSnapshot 为选择/填空作答；stepResults 为大题分步自评数组。
 */
public record MockAnswerRequest(
        @NotNull(message = "questionId 不能为空") Long questionId,
        String answerSnapshot,
        Object stepResults,
        Integer selfRating,
        Integer costMs) {
}
