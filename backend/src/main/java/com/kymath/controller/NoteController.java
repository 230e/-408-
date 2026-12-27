package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.dto.note.NoteRequest;
import com.kymath.security.SecurityUtils;
import com.kymath.service.NoteService;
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
@RequestMapping("/api/notes")
public class NoteController {

    private final NoteService noteService;

    public NoteController(NoteService noteService) {
        this.noteService = noteService;
    }

    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String source) {
        return Result.ok(noteService.list(SecurityUtils.currentUserId(), source));
    }

    @GetMapping("/exports")
    public Result<List<Map<String, Object>>> exports() {
        return Result.ok(noteService.exports(SecurityUtils.currentUserId()));
    }

    @PostMapping
    public Result<Map<String, Object>> create(@RequestBody NoteRequest req) {
        return Result.ok(noteService.create(SecurityUtils.currentUserId(), req));
    }

    @PutMapping("/{id}")
    public Result<Map<String, Object>> update(@PathVariable Long id, @RequestBody NoteRequest req) {
        return Result.ok(noteService.update(SecurityUtils.currentUserId(), id, req));
    }
}
