package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.dto.list.FlagRequest;
import com.kymath.dto.list.ListItemsRequest;
import com.kymath.dto.list.ListRequest;
import com.kymath.security.SecurityUtils;
import com.kymath.service.ListService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ListController {

    private final ListService listService;

    public ListController(ListService listService) {
        this.listService = listService;
    }

    @GetMapping("/lists")
    public Result<List<Map<String, Object>>> lists() {
        return Result.ok(listService.lists(SecurityUtils.currentUserId()));
    }

    @PostMapping("/lists")
    public Result<Map<String, Object>> create(@Valid @RequestBody ListRequest request) {
        return Result.ok(listService.create(SecurityUtils.currentUserId(), request));
    }

    @PutMapping("/lists/{id}")
    public Result<Map<String, Object>> update(@PathVariable Long id, @Valid @RequestBody ListRequest request) {
        return Result.ok(listService.update(SecurityUtils.currentUserId(), id, request));
    }

    @DeleteMapping("/lists/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        listService.delete(SecurityUtils.currentUserId(), id);
        return Result.ok(null);
    }

    @GetMapping("/lists/{id}/items")
    public Result<Map<String, Object>> items(@PathVariable Long id,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return Result.ok(listService.items(SecurityUtils.currentUserId(), id, page, size));
    }

    @PostMapping("/lists/{id}/items")
    public Result<Map<String, Object>> addItems(@PathVariable Long id,
                                                @Valid @RequestBody ListItemsRequest request) {
        return Result.ok(listService.addItems(SecurityUtils.currentUserId(), id, request));
    }

    @DeleteMapping("/lists/{id}/items/{questionId}")
    public Result<Void> removeItem(@PathVariable Long id, @PathVariable Long questionId) {
        listService.removeItem(SecurityUtils.currentUserId(), id, questionId);
        return Result.ok(null);
    }

    @PutMapping("/flags/{questionId}")
    public Result<Map<String, Object>> setFlag(@PathVariable Long questionId,
                                               @Valid @RequestBody FlagRequest request) {
        return Result.ok(listService.setFlag(SecurityUtils.currentUserId(), questionId, request));
    }

    @DeleteMapping("/flags/{questionId}")
    public Result<Void> removeFlag(@PathVariable Long questionId,
                                   @RequestParam(required = false) String flagType) {
        listService.removeFlag(SecurityUtils.currentUserId(), questionId, flagType);
        return Result.ok(null);
    }

    @GetMapping("/flags")
    public Result<List<Map<String, Object>>> flags(@RequestParam(required = false) String flagType) {
        return Result.ok(listService.flags(SecurityUtils.currentUserId(), flagType));
    }
}
