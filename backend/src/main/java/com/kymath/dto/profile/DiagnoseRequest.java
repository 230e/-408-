package com.kymath.dto.profile;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 四选一新手诊断分流（API §3.2）：NOT_STARTED / TOO_MANY_WRONG / GAP_FILL / FRESHMAN。
 */
public record DiagnoseRequest(
        @NotBlank(message = "choice 不能为空")
        @Pattern(regexp = "NOT_STARTED|TOO_MANY_WRONG|GAP_FILL|FRESHMAN", message = "choice 取值非法")
        String choice) {
}
