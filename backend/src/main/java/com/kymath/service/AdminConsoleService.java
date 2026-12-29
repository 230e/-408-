package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kymath.domain.entity.ExportTask;
import com.kymath.domain.entity.SysUser;
import com.kymath.domain.entity.UserProfile;
import com.kymath.mapper.ExportTaskMapper;
import com.kymath.mapper.SysUserMapper;
import com.kymath.mapper.UserProfileMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理后台只读聚合：用户管理列表与导出任务队列（基于 sys_user / user_profile / export_task）。
 * AI 配额、审计日志、纠错工单等表本期未建，相关字段返回 null 或空集合，前端按空态展示。
 */
@Service
public class AdminConsoleService {

    private final SysUserMapper userMapper;
    private final UserProfileMapper profileMapper;
    private final ExportTaskMapper exportMapper;

    public AdminConsoleService(SysUserMapper userMapper, UserProfileMapper profileMapper,
                               ExportTaskMapper exportMapper) {
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.exportMapper = exportMapper;
    }

    public Map<String, Object> users(String kw, String role, Integer status, String examType, int page, int size) {
        List<SysUser> all = userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .orderByAsc(SysUser::getId));
        Map<Long, UserProfile> profiles = new HashMap<>();
        for (UserProfile profile : profileMapper.selectList(null)) {
            profiles.put(profile.getUserId(), profile);
        }
        LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
        long active7d = all.stream()
                .filter(u -> u.getLastLoginAt() != null && u.getLastLoginAt().isAfter(weekAgo))
                .count();
        long disabled = all.stream()
                .filter(u -> u.getStatus() != null && u.getStatus() == 0)
                .count();

        String keyword = kw == null ? "" : kw.trim().toLowerCase();
        List<SysUser> filtered = new ArrayList<>();
        for (SysUser user : all) {
            if (!keyword.isEmpty()) {
                String haystack = ((user.getNickname() == null ? "" : user.getNickname())
                        + " " + (user.getEmail() == null ? "" : user.getEmail())).toLowerCase();
                if (!haystack.contains(keyword)) {
                    continue;
                }
            }
            if (role != null && !role.isBlank() && !role.equals(user.getRole())) {
                continue;
            }
            if (status != null && !status.equals(user.getStatus())) {
                continue;
            }
            if (examType != null && !examType.isBlank()) {
                UserProfile profile = profiles.get(user.getId());
                if (profile == null || !examType.equals(profile.getExamType())) {
                    continue;
                }
            }
            filtered.add(user);
        }

        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        int from = Math.min((p - 1) * s, filtered.size());
        int to = Math.min(from + s, filtered.size());
        List<Map<String, Object>> list = new ArrayList<>();
        for (SysUser user : filtered.subList(from, to)) {
            UserProfile profile = profiles.get(user.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", user.getId());
            row.put("nickname", user.getNickname());
            row.put("email", user.getEmail());
            row.put("role", user.getRole());
            row.put("status", user.getStatus() == null ? 1 : user.getStatus());
            row.put("createdAt", user.getCreatedAt());
            row.put("lastLoginAt", user.getLastLoginAt());
            row.put("examType", profile == null ? null : profile.getExamType());
            row.put("targetScore", profile == null ? null : profile.getTargetScore());
            row.put("currentStage", profile == null ? null : profile.getCurrentStage());
            row.put("diagnoseDone", profile != null && profile.getDiagnoseDone() != null && profile.getDiagnoseDone() == 1);
            list.add(row);
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", all.size());
        stats.put("active7d", active7d);
        stats.put("disabled", disabled);
        stats.put("pendingDeletion", 0);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", filtered.size());
        data.put("page", p);
        data.put("size", s);
        data.put("pages", (filtered.size() + s - 1) / s);
        data.put("stats", stats);
        return data;
    }

    public Map<String, Object> exports() {
        List<ExportTask> rows = exportMapper.selectList(Wrappers.<ExportTask>lambdaQuery()
                .orderByDesc(ExportTask::getCreatedAt)
                .orderByDesc(ExportTask::getId)
                .last("LIMIT 50"));
        Set<Long> userIds = rows.stream().map(ExportTask::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, SysUser> users = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (SysUser user : userMapper.selectBatchIds(userIds)) {
                users.put(user.getId(), user);
            }
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (ExportTask row : rows) {
            SysUser user = users.get(row.getUserId());
            String userLabel;
            if (user == null) {
                userLabel = "用户 " + row.getUserId();
            } else {
                String name = user.getNickname() == null || user.getNickname().isBlank()
                        ? user.getEmail() : user.getNickname();
                userLabel = name + " (" + user.getId() + ")";
            }
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", row.getId());
            map.put("kind", row.getKind());
            map.put("status", row.getStatus());
            map.put("userId", row.getUserId());
            map.put("userLabel", userLabel);
            map.put("fileSize", row.getFileSize());
            map.put("expireAt", row.getExpireAt());
            map.put("createdAt", row.getCreatedAt());
            list.add(map);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", list.size());
        return data;
    }
}
