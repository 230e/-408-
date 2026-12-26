package com.kymath.dto.attempt;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 服务端回写 verified 后的分步结果，持久化时按 snake_case 落 attempt.step_results。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StepResult {
    private Integer seq;
    private String selfRate;
    private String keyExpr;
    private Boolean verified;
}
