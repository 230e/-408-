package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.ReviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/review")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/today")
    public Result<List<Map<String, Object>>> today() {
        return Result.ok(reviewService.today(SecurityUtils.currentUserId()));
    }

    @PostMapping("/{id}/done")
    public Result<Map<String, Object>> done(@PathVariable Long id) {
        return Result.ok(reviewService.done(SecurityUtils.currentUserId(), id));
    }

    @GetMapping("/schedule")
    public Result<List<Map<String, Object>>> schedule(@RequestParam(required = false) Long kpId) {
        return Result.ok(reviewService.schedule(SecurityUtils.currentUserId(), kpId));
    }
}
