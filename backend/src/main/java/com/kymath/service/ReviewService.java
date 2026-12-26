package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.domain.entity.Mastery;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.ReviewSchedule;
import com.kymath.mapper.MasteryMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.ReviewScheduleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 抗遗忘复习：第 1/3/7/15 天复习点（API §3.6）。
 */
@Service
public class ReviewService {

    private final ReviewScheduleMapper reviewMapper;
    private final MasteryMapper masteryMapper;
    private final QuestionMapper questionMapper;
    private final MasteryEngine masteryEngine;

    public ReviewService(ReviewScheduleMapper reviewMapper, MasteryMapper masteryMapper,
                         QuestionMapper questionMapper, MasteryEngine masteryEngine) {
        this.reviewMapper = reviewMapper;
        this.masteryMapper = masteryMapper;
        this.questionMapper = questionMapper;
        this.masteryEngine = masteryEngine;
    }

    public List<Map<String, Object>> today(Long userId) {
        LocalDateTime endOfToday = LocalDate.now().plusDays(1).atStartOfDay();
        List<ReviewSchedule> schedules = reviewMapper.selectList(Wrappers.<ReviewSchedule>lambdaQuery()
                .eq(ReviewSchedule::getUserId, userId)
                .eq(ReviewSchedule::getStatus, "PENDING")
                .le(ReviewSchedule::getDueAt, endOfToday)
                .orderByAsc(ReviewSchedule::getDueAt));
        return mapAll(schedules);
    }

    public List<Map<String, Object>> schedule(Long userId, Long kpId) {
        List<ReviewSchedule> schedules = reviewMapper.selectList(Wrappers.<ReviewSchedule>lambdaQuery()
                .eq(ReviewSchedule::getUserId, userId)
                .eq(kpId != null, ReviewSchedule::getKpId, kpId)
                .orderByAsc(ReviewSchedule::getDueAt));
        return mapAll(schedules);
    }

    /**
     * 完成复习 → 推进 stage 并按下一档间隔生成新任务；同步 mastery 的复习阶段。
     */
    @Transactional
    public Map<String, Object> done(Long userId, Long id) {
        ReviewSchedule schedule = reviewMapper.selectById(id);
        if (schedule == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "复习任务不存在");
        }
        if (!schedule.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN_RESOURCE);
        }
        schedule.setStatus("DONE");
        reviewMapper.updateById(schedule);

        List<Integer> intervals = masteryEngine.reviewIntervals();
        int currentStage = schedule.getStage() == null ? 0 : schedule.getStage();
        int nextStage = currentStage + 1;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reviewId", schedule.getId());
        result.put("stage", currentStage);
        result.put("nextStage", nextStage);

        if (nextStage < intervals.size()) {
            ReviewSchedule next = new ReviewSchedule();
            next.setUserId(userId);
            next.setKpId(schedule.getKpId());
            next.setQuestionId(schedule.getQuestionId());
            next.setDueAt(LocalDateTime.now().plusDays(intervals.get(nextStage)));
            next.setStage(nextStage);
            next.setStatus("PENDING");
            reviewMapper.insert(next);
            result.put("nextDueAt", next.getDueAt());
        } else {
            result.put("nextDueAt", null);
        }

        if (schedule.getKpId() != null) {
            Mastery mastery = masteryMapper.selectOne(userId, schedule.getKpId());
            if (mastery != null) {
                mastery.setReviewStage(Math.min(nextStage, intervals.size() - 1));
                mastery.setLastReviewAt(LocalDateTime.now());
                masteryMapper.upsert(mastery);
            }
        }
        return result;
    }

    private List<Map<String, Object>> mapAll(List<ReviewSchedule> schedules) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ReviewSchedule schedule : schedules) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", schedule.getId());
            map.put("kpId", schedule.getKpId());
            map.put("questionId", schedule.getQuestionId());
            Question question = schedule.getQuestionId() == null ? null : questionMapper.selectById(schedule.getQuestionId());
            map.put("sourceCode", question == null ? null : question.getSourceCode());
            map.put("qNo", question == null ? null : question.getQNo());
            map.put("stem", question == null ? null : question.getStem());
            map.put("dueAt", schedule.getDueAt());
            map.put("stage", schedule.getStage());
            map.put("status", schedule.getStatus());
            map.put("overdue", schedule.getDueAt().isBefore(LocalDateTime.now()));
            list.add(map);
        }
        return list;
    }
}
