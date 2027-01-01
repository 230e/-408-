package com.kymath.controller;

import com.kymath.common.PageResult;
import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.QuestionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/questions")
public class QuestionController {

    private final QuestionService questionService;

    public QuestionController(QuestionService questionService) {
        this.questionService = questionService;
    }

    @GetMapping
    public Result<PageResult<Map<String, Object>>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Long kpId,
            @RequestParam(required = false) String examType,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer qType,
            @RequestParam(required = false) BigDecimal difficulty,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false") boolean scoreMissing,
            @RequestParam(defaultValue = "false") boolean corrected) {
        return Result.ok(questionService.list(page, size, kpId, examType, year, qType, difficulty,
                keyword, scoreMissing, corrected));
    }

    @GetMapping("/chapter-grid")
    public Result<Map<String, Object>> chapterGrid(
            @RequestParam String examType,
            @RequestParam Long chapterId,
            @RequestParam(required = false) Long pointId,
            @RequestParam(required = false) Integer year) {
        return Result.ok(questionService.chapterGrid(SecurityUtils.currentUserId(), examType, chapterId, pointId, year));
    }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id,
                                              @RequestParam(defaultValue = "false") boolean hideAnswer) {
        SecurityUtils.currentUserId();
        return Result.ok(questionService.detail(id, hideAnswer));
    }

    @GetMapping("/{id}/media")
    public Result<List<Map<String, Object>>> media(@PathVariable Long id) {
        return Result.ok(questionService.media(id));
    }
}
