package com.kymath.controller;

import com.kymath.common.Result;
import com.kymath.dto.profile.DiagnoseRequest;
import com.kymath.dto.profile.ProfileUpdateRequest;
import com.kymath.security.SecurityUtils;
import com.kymath.service.ProfileService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    public Result<Map<String, Object>> get() {
        return Result.ok(profileService.get(SecurityUtils.currentUserId()));
    }

    @PutMapping
    public Result<Map<String, Object>> update(@Valid @RequestBody ProfileUpdateRequest request) {
        return Result.ok(profileService.update(SecurityUtils.currentUserId(), request));
    }

    @PostMapping("/diagnose")
    public Result<Map<String, Object>> diagnose(@Valid @RequestBody DiagnoseRequest request) {
        return Result.ok(profileService.diagnose(SecurityUtils.currentUserId(), request.choice()));
    }
}
