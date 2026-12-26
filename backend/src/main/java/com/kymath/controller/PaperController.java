package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.QuestionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/papers")
public class PaperController {

    private final QuestionService questionService;

    public PaperController(QuestionService questionService) {
        this.questionService = questionService;
    }

    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String examType) {
        return Result.ok(questionService.papers(examType));
    }

    @GetMapping("/{id}/grid")
    public Result<Map<String, Object>> grid(@PathVariable Long id) {
        return Result.ok(questionService.grid(id, SecurityUtils.currentUserId()));
    }
}
