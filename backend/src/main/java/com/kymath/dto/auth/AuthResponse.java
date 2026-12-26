package com.kymath.dto.auth;

import java.util.Map;

/**
 * 登录 / 注册 / 刷新的统一响应结构，契约见 API §3.1。
 */
public record AuthResponse(
        String accessToken,
        long expiresIn,
        Map<String, Object> user,
        Map<String, Object> profile,
        String redirect) {
}
