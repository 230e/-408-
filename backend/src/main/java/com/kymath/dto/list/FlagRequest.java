package com.kymath.dto.list;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record FlagRequest(
        @NotBlank(message = "flagType 不能为空") String flagType,
        @Size(max = 255, message = "备注最长 255 字") String note) {
}
