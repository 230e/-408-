package com.kymath.service;

import com.kymath.mapper.AttemptMapper;
import com.kymath.mapper.MasteryMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 周报：正确率、有效刷题量、薄弱 Top5、平均掌握度（API §3.7）。
 * 文档提到的「掌握度净增」需要 mastery_log 明细表，本期 DDL 未包含，故不返回该字段，已在交付声明列明。
 */
@Service
public class ReportService {

    private final AttemptMapper attemptMapper;
    private final MasteryMapper masteryMapper;
    private final MasteryService masteryService;

    public ReportService(AttemptMapper attemptMapper, MasteryMapper masteryMapper, MasteryService masteryService) {
        this.attemptMapper = attemptMapper;
        this.masteryMapper = masteryMapper;
        this.masteryService = masteryService;
    }

    public Map<String, Object> weekly(Long userId) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(7);
        int mask = PlanService.examMask(masteryService.examTypeOf(userId));

        Map<String, Object> summary = attemptMapper.selectWeekSummary(userId, from, to);
        long total = toLong(summary.get("total"));
        long correctCount = toLong(summary.get("correctCount"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from);
        result.put("to", to);
        result.put("attemptCount", total);
        result.put("correctRate", total == 0 ? null : BigDecimal.valueOf(correctCount)
                .divide(BigDecimal.valueOf(total), 3, java.math.RoundingMode.HALF_UP));
        result.put("questionCount", toLong(summary.get("questionCount")));
        result.put("activeDays", toLong(summary.get("activeDays")));
        result.put("streakDays", calcStreak(attemptMapper.selectActiveDates(userId)));
        result.put("wrongTypeDist", attemptMapper.selectWeekWrongTypeDist(userId, from, to));
        result.put("weakTop5", masteryMapper.selectWeakTop(userId, mask, 5));
        result.put("masteryAvg", masteryMapper.selectAvgP(userId, mask));
        result.put("masteredKpCount", masteryMapper.countMastered(userId, mask, BigDecimal.valueOf(0.70)));
        result.put("note", "掌握度净增需 mastery_log 明细表，本期 DDL 未包含该表，未返回该字段");
        return result;
    }

    private long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    /**
     * 连续打卡：从最近活跃日（今天或昨天）往前逐日连续计数。
     */
    private int calcStreak(List<java.time.LocalDate> dates) {
        if (dates == null || dates.isEmpty()) {
            return 0;
        }
        java.time.LocalDate today = java.time.LocalDate.now();
        java.time.LocalDate latest = dates.get(0);
        if (!latest.equals(today) && !latest.equals(today.minusDays(1))) {
            return 0;
        }
        int streak = 0;
        java.time.LocalDate expect = latest;
        for (java.time.LocalDate date : dates) {
            if (!date.equals(expect)) {
                break;
            }
            streak++;
            expect = expect.minusDays(1);
        }
        return streak;
    }
}
