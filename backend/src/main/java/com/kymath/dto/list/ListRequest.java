package com.kymath.dto.list;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ListRequest(
        @NotBlank(message = "题单名称不能为空") @Size(max = 64, message = "题单名称最长 64 字") String name,
        @Size(max = 255, message = "题单描述最长 255 字") String description) {
}
