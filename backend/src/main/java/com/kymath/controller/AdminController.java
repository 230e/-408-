package com.kymath.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.Result;
import com.kymath.domain.entity.SysUser;
import com.kymath.mapper.SysUserMapper;
import com.kymath.security.SecurityUtils;
import com.kymath.service.AdminConsoleService;
import com.kymath.service.AdminImportService;
import com.kymath.service.AiGateway;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 管理后台（ADMIN）：题源 JSON 导入、批次查询、分步解析维护、健康检查。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminImportService importService;
    private final AdminConsoleService consoleService;
    private final SysUserMapper userMapper;
    private final StringRedisTemplate redis;
    private final AiGateway aiGateway;

    public AdminController(AdminImportService importService, AdminConsoleService consoleService,
                           SysUserMapper userMapper, StringRedisTemplate redis, AiGateway aiGateway) {
        this.importService = importService;
        this.consoleService = consoleService;
        this.userMapper = userMapper;
        this.redis = redis;
        this.aiGateway = aiGateway;
    }

    @GetMapping("/users")
    public Result<Map<String, Object>> users(@RequestParam(required = false) String kw,
                                             @RequestParam(required = false) String role,
                                             @RequestParam(required = false) Integer status,
                                             @RequestParam(required = false) String examType,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return Result.ok(consoleService.users(kw, role, status, examType, page, size));
    }

    @GetMapping("/exports")
    public Result<Map<String, Object>> exports() {
        return Result.ok(consoleService.exports());
    }

    @PostMapping("/questions/import")
    public Result<Map<String, Object>> importQuestions(@RequestBody JsonNode body,
                                                       @RequestHeader(value = "X-File-Name", required = false) String fileName) {
        String name = fileName == null || fileName.isBlank() ? "uploaded.json" : fileName;
        try {
            // 文件名可能含中文，前端以 URL 编码放在请求头里
            name = java.net.URLDecoder.decode(name, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            // 非法编码时保留原值
        }
        return Result.ok(importService.importSource(name, body, SecurityUtils.currentUserId()));
    }

    @GetMapping("/import/batches")
    public Result<Map<String, Object>> batches(@RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return Result.ok(importService.batches(page, size));
    }

    @PutMapping("/questions/{id}/steps")
    public Result<Map<String, Object>> updateSteps(@PathVariable Long id, @RequestBody JsonNode body) {
        return Result.ok(importService.updateSteps(id, body));
    }

    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        try {
            Long users = userMapper.selectCount(null);
            data.put("db", Map.of("status", "UP", "userCount", users));
        } catch (RuntimeException ex) {
            data.put("db", Map.of("status", "DOWN", "error", ex.getClass().getSimpleName()));
        }
        try (var connection = redis.getConnectionFactory().getConnection()) {
            data.put("redis", Map.of("status", "UP", "ping", connection.ping()));
        } catch (RuntimeException ex) {
            data.put("redis", Map.of("status", "DOWN", "error", ex.getClass().getSimpleName()));
        }
        data.put("aiService", aiGateway.health());
        return Result.ok(data);
    }

    /**
     * 触发 AI 服务离线重建 Qdrant 索引（API §3.10）：Redis 锁 lock:index:ingest 防并发。
     */
    @PostMapping("/index/rebuild")
    public Result<Map<String, Object>> rebuildIndex() {
        String lockKey = "lock:index:ingest";
        Boolean locked = redis.opsForValue().setIfAbsent(lockKey, "1", 10, TimeUnit.MINUTES);
        if (!Boolean.TRUE.equals(locked)) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "索引重建进行中，请稍后再试");
        }
        try {
            return Result.ok(aiGateway.internalPost("/api/internal/ai/index/rebuild", Map.of()));
        } finally {
            redis.delete(lockKey);
        }
    }

    /**
     * 仅为运维临时提权预留：把指定邮箱账号升为 ADMIN。需要数据库直连执行，不在对外接口暴露。
     */
    @SuppressWarnings("unused")
    private void promoteHint() {
        // UPDATE sys_user SET role = 'ADMIN' WHERE email = 'you@example.com';
    }
}
