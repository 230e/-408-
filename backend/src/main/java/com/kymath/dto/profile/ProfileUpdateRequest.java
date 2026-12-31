package com.kymath.dto.profile;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

public record ProfileUpdateRequest(
        @Pattern(regexp = "NUM1|NUM2|NUM3", message = "examType 仅支持 NUM1/NUM2/NUM3") String examType,
        @Min(value = 0, message = "目标分数下限 0") @Max(value = 150, message = "目标分数上限 150") Integer targetScore,
        @Pattern(regexp = "\\d{4}-\\d{2}-\\d{2}", message = "examDate 格式 yyyy-MM-dd") String examDate,
        @Min(value = 10, message = "每日可用分钟下限 10") @Max(value = 720, message = "每日可用分钟上限 720") Integer dailyMinutes,
        @Min(value = 5, message = "每日刷题目标下限 5") @Max(value = 200, message = "每日刷题目标上限 200") Integer dailyQuestions,
        @Pattern(regexp = "BASE|REINFORCE|SPRINT", message = "currentStage 仅支持 BASE/REINFORCE/SPRINT") String currentStage) {
}
