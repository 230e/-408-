package com.kymath.dto.mock;

import jakarta.validation.constraints.NotNull;

public record MockStartRequest(
        @NotNull(message = "paperId 不能为空") Long paperId) {
}
