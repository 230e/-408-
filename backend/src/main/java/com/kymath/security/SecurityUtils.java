package com.kymath.security;

import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.TraceContext;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static AuthUser currentOrNull() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser user) {
            return user;
        }
        return null;
    }

    public static AuthUser current() {
        AuthUser user = currentOrNull();
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHENTICATED, "未登录，traceId=" + TraceContext.traceId());
        }
        return user;
    }

    public static Long currentUserId() {
        return current().getId();
    }
}
