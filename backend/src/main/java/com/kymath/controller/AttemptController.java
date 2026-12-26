package com.kymath.controller;

import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.Result;
import com.kymath.dto.attempt.AttemptRequest;
import com.kymath.security.SecurityUtils;
import com.kymath.service.AttemptService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/attempts")
public class AttemptController {

    private final AttemptService attemptService;

    public AttemptController(AttemptService attemptService) {
        this.attemptService = attemptService;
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
