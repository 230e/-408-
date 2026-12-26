package com.kymath.security;

import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 签发与校验，HS256，secret 与 ai-service 共享（API §1.1）。
 */
@Service
public class JwtService {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";
    private static final String DENY_KEY_PREFIX = "jwt:deny:";

    private final AppProperties props;
    private final StringRedisTemplate redis;
    private final SecretKey key;

    public JwtService(AppProperties props, StringRedisTemplate redis) {
        this.props = props;
        this.redis = redis;
        this.key = Keys.hmacShaKeyFor(props.getJwt().getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public record IssuedToken(String token, long expiresIn, String jti) {
    }

    public IssuedToken issueAccess(Long userId, String email, String nickname, String role) {
        long ttl = props.getJwt().getAccessTtlSeconds();
        return issue(userId, email, nickname, role, TYPE_ACCESS, ttl);
    }

    public IssuedToken issueRefresh(Long userId, String role, boolean rememberMe) {
        long ttl = rememberMe ? props.getJwt().getRememberMeTtlSeconds() : props.getJwt().getRefreshTtlSeconds();
        return issue(userId, null, null, role, TYPE_REFRESH, ttl);
    }

    private IssuedToken issue(Long userId, String email, String nickname, String role, String type, long ttlSeconds) {
        Instant now = Instant.now();
        String jti = UUID.randomUUID().toString().replace("-", "");
        var builder = Jwts.builder()
                .subject(String.valueOf(userId))
                .id(jti)
                .claim("role", role)
                .claim("type", type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key);
        if (email != null) {
            builder.claim("email", email);
        }
        if (nickname != null) {
            builder.claim("nickname", nickname);
        }
        return new IssuedToken(builder.compact(), ttlSeconds, jti);
    }

    /**
     * 解析并校验签名与过期时间；类型不符抛 TOKEN_INVALID。
     */
    public Claims parse(String token, String expectedType) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            if (!expectedType.equals(claims.get("type", String.class))) {
                throw new BizException(ErrorCode.TOKEN_INVALID);
            }
            return claims;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
    }

    /**
     * 登出黑名单：jwt:deny:{jti}，有效期至 token 自然过期（API §1.1）。
     */
    public void deny(String jti, Date expiresAt) {
        if (jti == null || expiresAt == null) {
            return;
        }
        long ttl = Math.max(1, (expiresAt.getTime() - System.currentTimeMillis()) / 1000);
        redis.opsForValue().set(DENY_KEY_PREFIX + jti, "1", java.time.Duration.ofSeconds(ttl));
    }

    public boolean isDenied(String jti) {
        return jti != null && Boolean.TRUE.equals(redis.hasKey(DENY_KEY_PREFIX + jti));
    }
}
