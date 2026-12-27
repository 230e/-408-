package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.StatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/api/stats/heatmap")
    public Result<Map<String, Object>> heatmap(@RequestParam(required = false) String examType,
                                               @RequestParam(required = false) Integer yearFrom,
                                               @RequestParam(required = false) Integer yearTo,
                                               @RequestParam(required = false) Integer kpLevel) {
        return Result.ok(statsService.heatmap(SecurityUtils.currentUserId(), examType, yearFrom, yearTo, kpLevel));
    }
}
