package com.kymath.service;

import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.domain.entity.UserProfile;
import com.kymath.dto.profile.ProfileUpdateRequest;
import com.kymath.mapper.UserProfileMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class ProfileService {

    private final UserProfileMapper profileMapper;
    private final PlanService planService;

    public ProfileService(UserProfileMapper profileMapper, PlanService planService) {
        this.profileMapper = profileMapper;
        this.planService = planService;
    }

    public Map<String, Object> get(Long userId) {
        UserProfile profile = profileMapper.selectById(userId);
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学习档案不存在");
        }
        return map(profile);
    }

    @Transactional
    public Map<String, Object> update(Long userId, ProfileUpdateRequest req) {
        UserProfile profile = profileMapper.selectById(userId);
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学习档案不存在");
        }
        if (req.examType() != null) {
            profile.setExamType(req.examType());
        }
        if (req.targetScore() != null) {
            profile.setTargetScore(req.targetScore());
        }
        if (req.examDate() != null) {
            profile.setExamDate(LocalDate.parse(req.examDate()));
        }
        if (req.dailyMinutes() != null) {
            profile.setDailyMinutes(req.dailyMinutes());
        }
        if (req.dailyQuestions() != null) {
            profile.setDailyQuestions(req.dailyQuestions());
        }
        if (req.currentStage() != null) {
            profile.setCurrentStage(req.currentStage());
        }
        profileMapper.updateById(profile);
        return map(profile);
    }

    /**
     * 四选一新手诊断分流：标记 diagnoseDone 并按诊断结果生成首个学习计划（确定性，零 LLM）。
     */
    @Transactional
    public Map<String, Object> diagnose(Long userId, String choice) {
        UserProfile profile = profileMapper.selectById(userId);
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学习档案不存在");
        }
        profile.setDiagnoseDone(1);
        profile.setCurrentStage(switch (choice) {
            case "NOT_STARTED", "FRESHMAN" -> "BASE";
            case "TOO_MANY_WRONG" -> "REINFORCE";
            default -> "BASE";
        });
        profileMapper.updateById(profile);

        Map<String, Object> plan = planService.buildInitialPlan(userId, profile.getExamType(), choice,
                profile.getDailyMinutes() == null ? 120 : profile.getDailyMinutes());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("profile", map(profile));
        result.put("plan", plan);
        return result;
    }

    private Map<String, Object> map(UserProfile profile) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("examType", profile.getExamType());
        map.put("targetScore", profile.getTargetScore());
        map.put("examDate", profile.getExamDate());
        map.put("dailyMinutes", profile.getDailyMinutes());
        map.put("dailyQuestions", profile.getDailyQuestions());
        map.put("currentStage", profile.getCurrentStage());
        map.put("diagnoseDone", profile.getDiagnoseDone() != null && profile.getDiagnoseDone() == 1);
        return map;
    }
}
