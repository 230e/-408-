package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.config.AppProperties;
import com.kymath.dto.auth.AuthResponse;
import com.kymath.dto.auth.LoginRequest;
import com.kymath.dto.auth.RegisterRequest;
import com.kymath.dto.auth.SendCodeRequest;
import com.kymath.security.SecurityUtils;
import com.kymath.service.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AppProperties props;

    public AuthController(AuthService authService, AppProperties props) {
        this.authService = authService;
        this.props = props;
    }

    @PostMapping("/code")
    public Result<Map<String, Object>> sendCode(@Valid @RequestBody SendCodeRequest request) {
        authService.sendCode(request.email());
        return Result.ok(Map.of("sent", true, "expiresIn", props.getAuth().getCodeTtlSeconds()));
    }

    @PostMapping("/register")
    public ResponseEntity<Result<AuthResponse>> register(@Valid @RequestBody RegisterRequest request) {
        return withRefreshCookie(authService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<Result<AuthResponse>> login(@Valid @RequestBody LoginRequest request) {
        return withRefreshCookie(authService.login(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Result<AuthResponse>> refresh(HttpServletRequest request) {
        String refreshToken = null;
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (props.getJwt().getRefreshCookieName().equals(cookie.getName())) {
                    refreshToken = cookie.getValue();
                    break;
                }
            }
        }
        if (refreshToken == null || refreshToken.isBlank()) {
            return ResponseEntity.status(401).body(Result.fail(com.kymath.common.ErrorCode.UNAUTHENTICATED));
        }
        return withRefreshCookie(authService.refresh(refreshToken));
    }

    @PostMapping("/logout")
    public ResponseEntity<Result<Void>> logout(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        authService.logout(authorization);
        ResponseCookie expired = ResponseCookie.from(props.getJwt().getRefreshCookieName(), "")
                .httpOnly(true).secure(props.getJwt().isCookieSecure()).sameSite("Lax")
                .path("/api/auth").maxAge(Duration.ZERO).build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, expired.toString()).body(Result.ok());
    }

    @GetMapping("/me")
    public Result<Map<String, Object>> me() {
        return Result.ok(authService.me(SecurityUtils.current()));
    }

    private ResponseEntity<Result<AuthResponse>> withRefreshCookie(AuthService.LoginResult result) {
        ResponseCookie cookie = ResponseCookie.from(props.getJwt().getRefreshCookieName(), result.refreshToken())
                .httpOnly(true)
                .secure(props.getJwt().isCookieSecure())
                .sameSite("Lax")
                .path("/api/auth")
                .maxAge(Duration.ofSeconds(result.refreshTtlSeconds()))
                .build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(Result.ok(result.body()));
    }
}
