package com.kymath.dto.list;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record ListItemsRequest(
        @NotEmpty(message = "questionIds 不能为空") List<Long> questionIds) {
}
