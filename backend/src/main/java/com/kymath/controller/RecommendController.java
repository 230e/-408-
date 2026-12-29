package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.RecommendService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 可解释推荐（API §3.9）：取 recommend_log.reasonJson 原值、回写采纳标记。
 */
@RestController
@RequestMapping("/api/recommend")
public class RecommendController {

    private final RecommendService recommendService;

    public RecommendController(RecommendService recommendService) {
        this.recommendService = recommendService;
    }

    @GetMapping("/reason")
    public Result<Map<String, Object>> reason(@RequestParam Long logId) {
        return Result.ok(recommendService.reason(SecurityUtils.currentUserId(), logId));
    }

    @PostMapping("/reason/{logId}/adopt")
    public Result<Map<String, Object>> adopt(@PathVariable Long logId) {
        return Result.ok(recommendService.adopt(SecurityUtils.currentUserId(), logId));
    }
}
