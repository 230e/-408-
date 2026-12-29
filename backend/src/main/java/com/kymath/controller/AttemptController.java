package com.kymath.controller;

import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.Result;
import com.kymath.dto.attempt.AttemptRequest;
import com.kymath.security.AuthUser;
import com.kymath.security.SecurityUtils;
import com.kymath.service.AiGateway;
import com.kymath.service.AttemptService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/attempts")
public class AttemptController {

    private final AttemptService attemptService;
    private final AiGateway aiGateway;

    public AttemptController(AttemptService attemptService, AiGateway aiGateway) {
        this.attemptService = attemptService;
        this.aiGateway = aiGateway;
    }

    /**
     * 等价 POST /api/ai/ask 的快捷代理（API §3.5.5）：Java 校验作答归属后转发 AI 服务。
     */
    @PostMapping("/{id}/ask")
    public Result<Map<String, Object>> ask(@PathVariable Long id,
                                           @RequestBody(required = false) Map<String, Object> body) {
        AuthUser user = SecurityUtils.current();
        Map<String, Object> attempt = attemptService.attemptForAsk(id, user.getId());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("questionId", attempt.get("questionId"));
        payload.put("attemptId", id);
        payload.put("stuckStepNo", attempt.get("stuckStepNo"));
        payload.put("entryPoint", "ATTEMPT");
        payload.put("message", body != null && body.get("message") != null
                ? String.valueOf(body.get("message")) : "这道题我卡住了，请一步步引导我");
        if (body != null && body.get("threadId") != null) {
            payload.put("threadId", body.get("threadId"));
        }
        return Result.ok(aiGateway.ask(user.getId(), user.getRole(), payload));
    }

    @PostMapping
    public Result<Map<String, Object>> submit(@RequestHeader(value = "X-Idempotency-Key", required = false) String idemKey,
                                              @Valid @RequestBody AttemptRequest request,
                                              HttpServletResponse response) {
        if (idemKey == null || idemKey.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少 X-Idempotency-Key");
        }
        AttemptService.Outcome outcome = attemptService.submit(SecurityUtils.currentUserId(), idemKey.trim(), request);
        if (outcome.replay()) {
            response.setHeader("X-Idempotent-Replay", "true");
        }
        return Result.ok(outcome.data());
    }

    @GetMapping
    public Result<List<Map<String, Object>>> history(@RequestParam(required = false) Long questionId) {
        return Result.ok(attemptService.history(SecurityUtils.currentUserId(), questionId));
    }
}
