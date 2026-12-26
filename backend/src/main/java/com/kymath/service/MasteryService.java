package com.kymath.service;

import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.Mastery;
import com.kymath.domain.entity.UserProfile;
import com.kymath.mapper.AttemptMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.MasteryMapper;
import com.kymath.mapper.UserProfileMapper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 掌握度与学情报告，全部按 examType 过滤大纲（API §3.7）。
 */
@Service
public class MasteryService {

    private final MasteryMapper masteryMapper;
    private final KnowledgePointMapper kpMapper;
    private final UserProfileMapper profileMapper;
    private final AttemptMapper attemptMapper;

    public MasteryService(MasteryMapper masteryMapper, KnowledgePointMapper kpMapper,
                          UserProfileMapper profileMapper, AttemptMapper attemptMapper) {
        this.masteryMapper = masteryMapper;
        this.kpMapper = kpMapper;
        this.profileMapper = profileMapper;
        this.attemptMapper = attemptMapper;
    }

    public String examTypeOf(Long userId) {
        UserProfile profile = profileMapper.selectById(userId);
        return profile == null || profile.getExamType() == null ? "NUM1" : profile.getExamType();
    }

    public List<Map<String, Object>> radar(Long userId) {
        int mask = PlanService.examMask(examTypeOf(userId));
        return masteryMapper.selectRadar(userId, mask);
    }

    /**
     * 全部考点的掌握度明细：考点图谱按行展示 p，前端只需一次请求。
     */
    public List<Map<String, Object>> list(Long userId) {
        int mask = PlanService.examMask(examTypeOf(userId));
        return masteryMapper.selectByUser(userId, mask);
    }

    public Map<String, Object> kpDetail(Long userId, Long kpId) {
        KnowledgePoint kp = kpMapper.selectById(kpId);
        if (kp == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "考点不存在");
        }
        int mask = PlanService.examMask(examTypeOf(userId));
        if ((kp.getApplicableExams() & mask) == 0) {
            throw new BizException(ErrorCode.KP_NOT_IN_EXAM);
        }
        Mastery mastery = masteryMapper.selectOne(userId, kpId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kpId", kpId);
        result.put("kpName", kp.getName());
        result.put("examFrequency", kp.getExamFrequency());
        result.put("difficultyAvg", kp.getDifficultyAvg());
        result.put("p", mastery == null ? 0.20 : mastery.getP());
        result.put("level", mastery == null ? 1 : mastery.getLevel());
        result.put("attemptCount", mastery == null ? 0 : mastery.getAttemptCount());
        result.put("correctCount", mastery == null ? 0 : mastery.getCorrectCount());
        result.put("reviewStage", mastery == null ? 0 : mastery.getReviewStage());
        result.put("lastReviewAt", mastery == null ? null : mastery.getLastReviewAt());
        result.put("wrongTypeDist", attemptMapper.selectWrongTypeDistByKp(userId, kpId));
        return result;
    }
}
