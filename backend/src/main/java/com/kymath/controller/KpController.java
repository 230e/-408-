package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.KpService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/kp")
public class KpController {

    private final KpService kpService;

    public KpController(KpService kpService) {
        this.kpService = kpService;
    }

    @GetMapping("/tree")
    public Result<List<Map<String, Object>>> tree(@RequestParam(required = false) String examType) {
        return Result.ok(kpService.tree(examType));
    }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.ok(kpService.detail(id));
    }

    @GetMapping("/{id}/ancestors")
    public Result<List<Map<String, Object>>> ancestors(@PathVariable Long id,
                                                       @RequestParam(defaultValue = "3") int maxDepth) {
        return Result.ok(kpService.ancestors(SecurityUtils.currentUserId(), id, Math.min(Math.max(maxDepth, 1), 10)));
    }

    @GetMapping("/frequency")
    public Result<List<Map<String, Object>>> frequency(@RequestParam(required = false) String examType) {
        return Result.ok(kpService.frequency(examType));
    }
}
