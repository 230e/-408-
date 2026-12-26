package com.kymath.controller;

import com.kymath.common.PageResult;
import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.WrongBookService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/wrong-book")
public class WrongBookController {

    private final WrongBookService wrongBookService;

    public WrongBookController(WrongBookService wrongBookService) {
        this.wrongBookService = wrongBookService;
    }

    @GetMapping
    public Result<PageResult<Map<String, Object>>> list(@RequestParam(required = false) Long kpId,
                                                        @RequestParam(required = false) Integer cleared,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "20") int size) {
        return Result.ok(wrongBookService.list(SecurityUtils.currentUserId(), kpId, cleared, page, size));
    }

    @DeleteMapping("/{id}")
    public Result<Void> clear(@PathVariable Long id) {
        wrongBookService.clear(SecurityUtils.currentUserId(), id);
        return Result.ok();
    }
}
