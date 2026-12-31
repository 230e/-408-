package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.PlanService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/plan")
public class PlanController {

    private final PlanService planService;

    public PlanController(PlanService planService) {
        this.planService = planService;
    }

    @GetMapping("/today")
    public Result<Map<String, Object>> today() {
        return Result.ok(planService.today(SecurityUtils.currentUserId()));
    }

    @PutMapping("/today")
    public Result<Map<String, Object>> updateToday(@RequestBody List<Map<String, Object>> updates) {
        return Result.ok(planService.updateToday(SecurityUtils.currentUserId(), updates));
    }

    @GetMapping("/week")
    public Result<Map<String, Object>> week() {
        return Result.ok(planService.week(SecurityUtils.currentUserId()));
    }

    @GetMapping("/daily")
    public Result<Map<String, Object>> daily() {
        return Result.ok(planService.daily(SecurityUtils.currentUserId()));
    }

    @PutMapping("/daily/target")
    public Result<Map<String, Object>> setDailyTarget(@RequestBody Map<String, Object> body) {
        Integer target = body.get("target") instanceof Number number ? number.intValue() : null;
        return Result.ok(planService.setDailyTarget(SecurityUtils.currentUserId(), target));
    }

    @PostMapping("/daily/checkin")
    public Result<Map<String, Object>> checkin(@RequestBody(required = false) Map<String, Object> body) {
        boolean checked = body == null || !Boolean.FALSE.equals(body.get("checked"));
        return Result.ok(planService.checkin(SecurityUtils.currentUserId(), checked));
    }

    @PostMapping("/rebalance")
    public Result<Map<String, Object>> rebalance() {
        return Result.ok(planService.rebalance(SecurityUtils.currentUserId()));
    }

    @GetMapping("/history")
    public Result<List<Map<String, Object>>> history() {
        return Result.ok(planService.history(SecurityUtils.currentUserId()));
    }

    @GetMapping("/drafts/{id}")
    public Result<Map<String, Object>> draft(@PathVariable Long id) {
        return Result.ok(planService.draft(SecurityUtils.currentUserId(), id));
    }

    @PostMapping("/drafts/{id}/confirm")
    public Result<Map<String, Object>> confirmDraft(@PathVariable Long id) {
        return Result.ok(planService.confirmDraft(SecurityUtils.currentUserId(), id));
    }
}
