package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.config.AppProperties;
import com.kymath.domain.entity.SysUser;
import com.kymath.domain.entity.UserProfile;
import com.kymath.dto.auth.AuthResponse;
import com.kymath.dto.auth.LoginRequest;
import com.kymath.dto.auth.RegisterRequest;
import com.kymath.mapper.SysUserMapper;
import com.kymath.mapper.UserProfileMapper;
import com.kymath.security.AuthUser;
import com.kymath.security.JwtService;
import io.jsonwebtoken.Claims;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 认证：邮箱验证码 + BCrypt + JWT HS256（access 2h / refresh 7d / 记住我 30d），契约见 API §1、§3.1。
 */
@Service
public class AuthService {

    private final SysUserMapper userMapper;
    private final UserProfileMapper profileMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final CaptchaService captchaService;
    private final AppProperties props;

    public AuthService(SysUserMapper userMapper, UserProfileMapper profileMapper, PasswordEncoder passwordEncoder,
                       JwtService jwtService, CaptchaService captchaService, AppProperties props) {
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.captchaService = captchaService;
        this.props = props;
    }

    public record LoginResult(AuthResponse body, String refreshToken, long refreshTtlSeconds) {
    }

    public void sendCode(String email) {
        captchaService.send(email);
    }

    @Transactional
    public LoginResult register(RegisterRequest req) {
        captchaService.verify(req.email(), req.captcha());
        Long exists = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getEmail, req.email()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "该邮箱已注册");
        }
        SysUser user = new SysUser();
        user.setEmail(req.email());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setNickname(req.nickname() == null || req.nickname().isBlank()
                ? req.email().substring(0, Math.min(8, req.email().indexOf('@'))) : req.nickname());
        user.setRole("USER");
        user.setStatus(1);
        user.setLastLoginAt(LocalDateTime.now());
        userMapper.insert(user);

        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        profile.setExamType(req.examType() == null ? "NUM1" : req.examType());
        profile.setDailyMinutes(120);
        profile.setDiagnoseDone(0);
        profile.setCurrentStage("BASE");
        profileMapper.insert(profile);

        return issue(user, profile, false, null);
    }

    public LoginResult login(LoginRequest req) {
        if (props.getAuth().isCaptchaEnabled()) {
            if (req.captcha() == null || req.captcha().isBlank()) {
                throw new BizException(ErrorCode.CAPTCHA_INVALID, "验证码不能为空");
            }
            captchaService.verify(req.email(), req.captcha());
        }
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getEmail, req.email()));
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.UNAUTHENTICATED, "邮箱或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(ErrorCode.FORBIDDEN_ROLE, "账号已禁用");
        }
        user.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(user);
        UserProfile profile = profileMapper.selectById(user.getId());
        String redirect = sanitizeRedirect(req.redirect());
        return issue(user, profile, Boolean.TRUE.equals(req.rememberMe()), redirect);
    }

    public LoginResult refresh(String refreshToken) {
        Claims claims = jwtService.parse(refreshToken, JwtService.TYPE_REFRESH);
        if (jwtService.isDenied(claims.getId())) {
            throw new BizException(ErrorCode.TOKEN_DENIED);
        }
        SysUser user = userMapper.selectById(Long.valueOf(claims.getSubject()));
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        jwtService.deny(claims.getId(), claims.getExpiration());
        UserProfile profile = profileMapper.selectById(user.getId());
        boolean rememberMe = claims.getExpiration().getTime() - claims.getIssuedAt().getTime()
                > props.getJwt().getRefreshTtlSeconds() * 1000L;
        return issue(user, profile, rememberMe, null);
    }

    public void logout(String bearerToken) {
        if (bearerToken == null || !bearerToken.startsWith("Bearer ")) {
            return;
        }
        Claims claims = jwtService.parse(bearerToken.substring(7).trim(), JwtService.TYPE_ACCESS);
        jwtService.deny(claims.getId(), claims.getExpiration());
    }

    public Map<String, Object> me(AuthUser authUser) {
        SysUser user = userMapper.selectById(authUser.getId());
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHENTICATED);
        }
        UserProfile profile = profileMapper.selectById(user.getId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("user", userMap(user));
        data.put("profile", profileMap(profile));
        return data;
    }

    private LoginResult issue(SysUser user, UserProfile profile, boolean rememberMe, String redirect) {
        JwtService.IssuedToken access = jwtService.issueAccess(
                user.getId(), user.getEmail(), user.getNickname(), user.getRole());
        JwtService.IssuedToken refresh = jwtService.issueRefresh(user.getId(), user.getRole(), rememberMe);
        AuthResponse body = new AuthResponse(access.token(), access.expiresIn(),
                userMap(user), profileMap(profile), redirect);
        return new LoginResult(body, refresh.token(), refresh.expiresIn());
    }

    private Map<String, Object> userMap(SysUser user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", user.getId());
        map.put("email", user.getEmail());
        map.put("nickname", user.getNickname());
        map.put("role", user.getRole());
        return map;
    }

    private Map<String, Object> profileMap(UserProfile profile) {
        if (profile == null) {
            return Map.of();
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("examType", profile.getExamType());
        map.put("targetScore", profile.getTargetScore());
        map.put("examDate", profile.getExamDate());
        map.put("diagnoseDone", profile.getDiagnoseDone() != null && profile.getDiagnoseDone() == 1);
        return map;
    }

    /**
     * redirect 白名单校验，只允许站内相对路径（API §1.1）。
     */
    private String sanitizeRedirect(String redirect) {
        if (redirect == null || redirect.isBlank()) {
            return null;
        }
        if (!redirect.startsWith("/") || redirect.startsWith("//")) {
            return null;
        }
        for (String allowed : props.getAuth().getRedirectWhitelist()) {
            if (redirect.equals(allowed) || redirect.startsWith(allowed + "/") || redirect.startsWith(allowed + "?")) {
                return redirect;
            }
        }
        return null;
    }
}
