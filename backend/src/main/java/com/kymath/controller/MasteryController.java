package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.MasteryService;
import com.kymath.service.ReportService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class MasteryController {

    private final MasteryService masteryService;
    private final ReportService reportService;

    public MasteryController(MasteryService masteryService, ReportService reportService) {
        this.masteryService = masteryService;
        this.reportService = reportService;
    }

    @GetMapping("/api/mastery/radar")
    public Result<List<Map<String, Object>>> radar() {
        return Result.ok(masteryService.radar(SecurityUtils.currentUserId()));
    }

    @GetMapping("/api/mastery/kps")
    public Result<List<Map<String, Object>>> kps() {
        return Result.ok(masteryService.list(SecurityUtils.currentUserId()));
    }

    @GetMapping("/api/mastery/kp/{id}")
    public Result<Map<String, Object>> kp(@PathVariable Long id) {
        return Result.ok(masteryService.kpDetail(SecurityUtils.currentUserId(), id));
    }

    @GetMapping("/api/report/weekly")
    public Result<Map<String, Object>> weekly() {
        return Result.ok(reportService.weekly(SecurityUtils.currentUserId()));
    }
}
