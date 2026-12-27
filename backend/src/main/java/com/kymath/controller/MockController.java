package com.kymath.controller;

import com.kymath.common.PageResult;
import com.kymath.common.Result;
import com.kymath.dto.mock.MockAnswerRequest;
import com.kymath.dto.mock.MockStartRequest;
import com.kymath.security.SecurityUtils;
import com.kymath.service.MockService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/mock")
public class MockController {

    private final MockService mockService;

    public MockController(MockService mockService) {
        this.mockService = mockService;
    }

    @PostMapping("/exams")
    public Result<Map<String, Object>> start(@Valid @RequestBody MockStartRequest request) {
        return Result.ok(mockService.start(SecurityUtils.currentUserId(), request.paperId()));
    }

    @GetMapping("/exams")
    public Result<PageResult<Map<String, Object>>> history(@RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        return Result.ok(mockService.history(SecurityUtils.currentUserId(), page, size));
    }

    @GetMapping("/exams/{mockId}")
    public Result<Map<String, Object>> resume(@PathVariable Long mockId) {
        return Result.ok(mockService.resume(SecurityUtils.currentUserId(), mockId));
    }

    @PutMapping("/exams/{mockId}/answers")
    public Result<Map<String, Object>> saveAnswer(@PathVariable Long mockId,
                                                  @Valid @RequestBody MockAnswerRequest request) {
        return Result.ok(mockService.saveAnswer(SecurityUtils.currentUserId(), mockId, request));
    }

    @PostMapping("/exams/{mockId}/submit")
    public Result<Map<String, Object>> submit(@PathVariable Long mockId) {
        return Result.ok(mockService.submit(SecurityUtils.currentUserId(), mockId));
    }
}
