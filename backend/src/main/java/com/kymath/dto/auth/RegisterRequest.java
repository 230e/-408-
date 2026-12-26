package com.kymath.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "邮箱不能为空") @Email(message = "邮箱格式不正确") String email,
        @NotBlank(message = "密码不能为空") @Size(min = 8, max = 32, message = "密码长度需 8~32 位") String password,
        @Size(max = 32, message = "昵称最长 32 字符") String nickname,
        @Pattern(regexp = "NUM1|NUM2|NUM3", message = "examType 仅支持 NUM1/NUM2/NUM3") String examType,
        @NotBlank(message = "验证码不能为空") String captcha) {
}
