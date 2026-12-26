package com.kymath.security;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 认证后的当前用户，user_id 一律来自 JWT，不接受客户端传入（API §1.3）。
 */
@Data
@AllArgsConstructor
public class AuthUser {

    private Long id;
    private String email;
    private String nickname;
    private String role;
}
