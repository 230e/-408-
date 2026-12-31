package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.domain.entity.Attempt;
import com.kymath.domain.entity.DailyCheckin;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.PlanDraft;
import com.kymath.domain.entity.PlanTask;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.ReviewSchedule;
import com.kymath.domain.entity.StudyPlan;
import com.kymath.domain.entity.UserProfile;
import com.kymath.mapper.AttemptMapper;
import com.kymath.mapper.DailyCheckinMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.MasteryMapper;
import com.kymath.mapper.PlanDraftMapper;
import com.kymath.mapper.PlanTaskMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.ReviewScheduleMapper;
import com.kymath.mapper.StudyPlanMapper;
import com.kymath.mapper.UserProfileMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 学习计划：确定性落库与今日任务读取。
 * 草案生成走 AI 服务（本期在后端范围外），这里只做「诊断后首次学习路径」与「今日任务」。
 */
@Service
public class PlanService {

    private static final Logger log = LoggerFactory.getLogger(PlanService.class);
    private static final int PLAN_DAYS = 7;
    private static final int TASKS_PER_DAY = 2;
    private static final int DEFAULT_DAILY_QUESTIONS = 20;
    private static final BigDecimal OVERLOAD_THRESHOLD = new BigDecimal("0.60");

    private final StudyPlanMapper planMapper;
    private final PlanTaskMapper taskMapper;
    private final KnowledgePointMapper kpMapper;
    private final QuestionMapper questionMapper;
    private final UserProfileMapper profileMapper;
    private final MasteryMapper masteryMapper;
    private final ReviewScheduleMapper reviewScheduleMapper;
    private final PlanDraftMapper draftMapper;
    private final AttemptMapper attemptMapper;
    private final DailyCheckinMapper dailyCheckinMapper;
    private final StringRedisTemplate redis;

    public PlanService(StudyPlanMapper planMapper, PlanTaskMapper taskMapper,
                       KnowledgePointMapper kpMapper, QuestionMapper questionMapper,
                       UserProfileMapper profileMapper, MasteryMapper masteryMapper,
                       ReviewScheduleMapper reviewScheduleMapper, PlanDraftMapper draftMapper,
                       AttemptMapper attemptMapper, DailyCheckinMapper dailyCheckinMapper,
                       StringRedisTemplate redis) {
        this.planMapper = planMapper;
        this.taskMapper = taskMapper;
        this.kpMapper = kpMapper;
        this.questionMapper = questionMapper;
        this.profileMapper = profileMapper;
        this.masteryMapper = masteryMapper;
        this.reviewScheduleMapper = reviewScheduleMapper;
        this.draftMapper = draftMapper;
        this.attemptMapper = attemptMapper;
        this.dailyCheckinMapper = dailyCheckinMapper;
        this.redis = redis;
    }

    public static int examMask(String examType) {
        return switch (examType) {
            case "NUM2" -> 2;
            case "NUM3" -> 4;
            default -> 1;
        };
    }

    /**
     * 诊断分流后生成首个学习计划：按考点 sort_no 顺序排 7 天任务，每天 2 个考点任务。
     */
    @Transactional
    public Map<String, Object> buildInitialPlan(Long userId, String examType, String choice, int dailyMinutes) {
        int mask = examMask(examType);
        List<KnowledgePoint> kps = kpMapper.selectList(Wrappers.<KnowledgePoint>lambdaQuery()
                .eq(KnowledgePoint::getLevel, 3)
                .apply("(applicable_exams & {0}) > 0", mask)
                .orderByAsc(KnowledgePoint::getSortNo));

        LocalDate start = LocalDate.now();
        StudyPlan plan = new StudyPlan();
        plan.setUserId(userId);
        plan.setStartDate(start);
        plan.setEndDate(start.plusDays(PLAN_DAYS - 1L));
        plan.setGoalJson(JsonUtils.toJson(Map.of(
                "examType", examType, "choice", choice, "dailyMinutes", dailyMinutes)));
        plan.setVersion(1);
        planMapper.insert(plan);

        int perTaskMinutes = Math.max(15, dailyMinutes / TASKS_PER_DAY);
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (int i = 0; i < kps.size() && i < PLAN_DAYS * TASKS_PER_DAY; i++) {
            KnowledgePoint kp = kps.get(i);
            PlanTask task = new PlanTask();
            task.setPlanId(plan.getId());
            task.setUserId(userId);
            task.setTaskDate(start.plusDays(i / TASKS_PER_DAY));
            task.setTaskType("KP_STUDY");
            task.setKpId(kp.getId());
            task.setEstMinutes(perTaskMinutes);
            List<Question> questions = questionMapper.selectByKp(kp.getId(), examType, null);
            List<Long> ids = questions.stream().limit(5).map(Question::getId).toList();
            task.setQuestionIds(JsonUtils.toJson(ids));
            task.setWhy("诊断后按考纲顺序安排");
            task.setStatus("PENDING");
            taskMapper.insert(task);
            tasks.add(taskMap(task, kp.getName()));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("planId", plan.getId());
        result.put("version", plan.getVersion());
        result.put("startDate", plan.getStartDate());
        result.put("endDate", plan.getEndDate());
        result.put("tasks", tasks);
        return result;
    }

    public Map<String, Object> today(Long userId) {
        List<PlanTask> tasks = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .eq(PlanTask::getTaskDate, LocalDate.now())
                .orderByAsc(PlanTask::getId));
        Map<Long, String> kpNames = new LinkedHashMap<>();
        for (PlanTask task : tasks) {
            if (task.getKpId() != null) {
                KnowledgePoint kp = kpMapper.selectById(task.getKpId());
                kpNames.put(task.getKpId(), kp == null ? null : kp.getName());
            }
        }
        List<Map<String, Object>> list = tasks.stream()
                .map(t -> taskMap(t, kpNames.get(t.getKpId())))
                .toList();
        long done = tasks.stream().filter(t -> "DONE".equals(t.getStatus())).count();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("taskDate", LocalDate.now());
        result.put("total", tasks.size());
        result.put("done", done);
        result.put("tasks", list);
        return result;
    }

    /**
     * 学习计划页：当前最新计划版本 + 本周（周一至周日）任务看板 + 档案摘要。
     */
    public Map<String, Object> week(Long userId) {
        LocalDate today = LocalDate.now();
        LocalDate monday = today.with(java.time.DayOfWeek.MONDAY);
        LocalDate sunday = monday.plusDays(6);

        UserProfile profile = profileMapper.selectById(userId);
        StudyPlan plan = planMapper.selectOne(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getUserId, userId)
                .orderByDesc(StudyPlan::getVersion)
                .last("LIMIT 1"));
        List<PlanTask> tasks = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .between(PlanTask::getTaskDate, monday, sunday)
                .orderByAsc(PlanTask::getTaskDate)
                .orderByAsc(PlanTask::getId));

        Map<Long, String> kpNames = new LinkedHashMap<>();
        for (PlanTask task : tasks) {
            if (task.getKpId() != null && !kpNames.containsKey(task.getKpId())) {
                KnowledgePoint kp = kpMapper.selectById(task.getKpId());
                kpNames.put(task.getKpId(), kp == null ? null : kp.getName());
            }
        }
        Map<LocalDate, List<Map<String, Object>>> byDate = new LinkedHashMap<>();
        for (PlanTask task : tasks) {
            byDate.computeIfAbsent(task.getTaskDate(), key -> new ArrayList<>())
                    .add(taskMap(task, kpNames.get(task.getKpId())));
        }

        String[] weekNames = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        List<Map<String, Object>> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate date = monday.plusDays(i);
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("date", date);
            day.put("weekday", weekNames[i]);
            day.put("isToday", date.equals(today));
            day.put("tasks", byDate.getOrDefault(date, List.of()));
            days.add(day);
        }
        long done = tasks.stream().filter(t -> "DONE".equals(t.getStatus())).count();

        // 周目标量化：掌握考点数 / 刷题数 / 消灭错题任务数 / 时长
        Set<Long> kpAll = new LinkedHashSet<>();
        Set<Long> kpDone = new LinkedHashSet<>();
        Set<Long> questionAll = new LinkedHashSet<>();
        int wrongTarget = 0;
        int wrongDone = 0;
        int minutesTarget = 0;
        int minutesDone = 0;
        for (PlanTask task : tasks) {
            boolean isDone = "DONE".equals(task.getStatus());
            if (task.getKpId() != null) {
                kpAll.add(task.getKpId());
                if (isDone) {
                    kpDone.add(task.getKpId());
                }
            }
            List<Long> qids = JsonUtils.parse(task.getQuestionIds(), new TypeReference<List<Long>>() {
            });
            if (qids != null) {
                questionAll.addAll(qids);
            }
            if ("REVIEW".equals(task.getTaskType()) || "VARIANT_DRILL".equals(task.getTaskType())) {
                wrongTarget++;
                if (isDone) {
                    wrongDone++;
                }
            }
            int est = task.getEstMinutes() == null ? 0 : task.getEstMinutes();
            minutesTarget += est;
            if (isDone) {
                minutesDone += est;
            }
        }
        long weekAttempts = attemptMapper.selectCount(Wrappers.<Attempt>lambdaQuery()
                .eq(Attempt::getUserId, userId)
                .ge(Attempt::getCreatedAt, monday.atStartOfDay())
                .lt(Attempt::getCreatedAt, monday.plusDays(7).atStartOfDay()));
        Map<String, Object> goals = new LinkedHashMap<>();
        goals.put("kpTarget", kpAll.size());
        goals.put("kpDone", kpDone.size());
        goals.put("questionTarget", questionAll.size());
        goals.put("questionDone", weekAttempts);
        goals.put("wrongTarget", wrongTarget);
        goals.put("wrongDone", wrongDone);
        goals.put("minutesTarget", minutesTarget);
        goals.put("minutesDone", minutesDone);

        Map<String, Object> week = new LinkedHashMap<>();
        week.put("from", monday);
        week.put("to", sunday);
        week.put("done", done);
        week.put("total", tasks.size());
        week.put("goals", goals);
        week.put("days", days);

        Map<String, Object> planMap = null;
        if (plan != null) {
            planMap = new LinkedHashMap<>();
            planMap.put("planId", plan.getId());
            planMap.put("version", plan.getVersion());
            planMap.put("startDate", plan.getStartDate());
            planMap.put("endDate", plan.getEndDate());
            planMap.put("createdAt", plan.getCreatedAt());
        }
        Map<String, Object> profileMap = new LinkedHashMap<>();
        profileMap.put("examType", profile == null ? "NUM1" : profile.getExamType());
        profileMap.put("targetScore", profile == null ? null : profile.getTargetScore());
        profileMap.put("dailyMinutes", profile == null ? null : profile.getDailyMinutes());
        profileMap.put("currentStage", profile == null || profile.getCurrentStage() == null ? "BASE" : profile.getCurrentStage());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("plan", planMap);
        result.put("week", week);
        result.put("profile", profileMap);
        return result;
    }

    /**
     * 每日刷题计划（背单词式）：今天做够 N 道题，完成后打卡；返回本周 7 天打卡情况。
     */
    public Map<String, Object> daily(Long userId) {
        LocalDate today = LocalDate.now();
        LocalDate monday = today.with(java.time.DayOfWeek.MONDAY);
        UserProfile profile = profileMapper.selectById(userId);
        int target = profile == null || profile.getDailyQuestions() == null || profile.getDailyQuestions() < 1
                ? DEFAULT_DAILY_QUESTIONS : profile.getDailyQuestions();
        long doneToday = attemptMapper.countDistinctQuestions(userId,
                today.atStartOfDay(), today.plusDays(1).atStartOfDay());
        List<DailyCheckin> checkins = dailyCheckinMapper.selectList(Wrappers.<DailyCheckin>lambdaQuery()
                .eq(DailyCheckin::getUserId, userId)
                .between(DailyCheckin::getCheckinDate, monday, monday.plusDays(6)));
        Set<LocalDate> checkedDates = new LinkedHashSet<>();
        for (DailyCheckin checkin : checkins) {
            checkedDates.add(checkin.getCheckinDate());
        }
        Map<LocalDate, Long> doneByDate = new LinkedHashMap<>();
        for (Map<String, Object> row : attemptMapper.countDailyQuestions(userId,
                monday.atStartOfDay(), monday.plusDays(7).atStartOfDay())) {
            Object dayValue = row.get("d");
            Object cnt = row.get("cnt");
            if (dayValue != null && cnt instanceof Number number) {
                doneByDate.put(LocalDate.parse(String.valueOf(dayValue).substring(0, 10)), number.longValue());
            }
        }
        String[] weekNames = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        List<Map<String, Object>> days = new ArrayList<>();
        int checkedCount = 0;
        for (int i = 0; i < 7; i++) {
            LocalDate date = monday.plusDays(i);
            boolean checked = checkedDates.contains(date);
            if (checked) {
                checkedCount++;
            }
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("date", date);
            day.put("weekday", weekNames[i]);
            day.put("done", doneByDate.getOrDefault(date, 0L));
            day.put("target", target);
            day.put("checked", checked);
            day.put("isToday", date.equals(today));
            day.put("isFuture", date.isAfter(today));
            days.add(day);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", today);
        result.put("target", target);
        result.put("done", doneToday);
        result.put("checked", checkedDates.contains(today));
        result.put("weekFrom", monday);
        result.put("weekTo", monday.plusDays(6));
        result.put("checkedCount", checkedCount);
        result.put("days", days);
        return result;
    }

    @Transactional
    public Map<String, Object> setDailyTarget(Long userId, Integer target) {
        if (target == null || target < 5 || target > 200) {
            throw new BizException(ErrorCode.PARAM_INVALID, "每日刷题目标请在 5~200 道之间");
        }
        UserProfile profile = profileMapper.selectById(userId);
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学习档案不存在");
        }
        profile.setDailyQuestions(target);
        profileMapper.updateById(profile);
        return daily(userId);
    }

    @Transactional
    public Map<String, Object> checkin(Long userId, Boolean checked) {
        LocalDate today = LocalDate.now();
        DailyCheckin existing = dailyCheckinMapper.selectOne(Wrappers.<DailyCheckin>lambdaQuery()
                .eq(DailyCheckin::getUserId, userId)
                .eq(DailyCheckin::getCheckinDate, today)
                .last("LIMIT 1"));
        if (Boolean.FALSE.equals(checked)) {
            if (existing != null) {
                dailyCheckinMapper.deleteById(existing.getId());
            }
            return daily(userId);
        }
        UserProfile profile = profileMapper.selectById(userId);
        int target = profile == null || profile.getDailyQuestions() == null || profile.getDailyQuestions() < 1
                ? DEFAULT_DAILY_QUESTIONS : profile.getDailyQuestions();
        long doneToday = attemptMapper.countDistinctQuestions(userId,
                today.atStartOfDay(), today.plusDays(1).atStartOfDay());
        if (existing == null) {
            DailyCheckin checkin = new DailyCheckin();
            checkin.setUserId(userId);
            checkin.setCheckinDate(today);
            checkin.setTargetSnapshot(target);
            checkin.setDoneSnapshot((int) doneToday);
            dailyCheckinMapper.insert(checkin);
        } else {
            existing.setTargetSnapshot(target);
            existing.setDoneSnapshot((int) doneToday);
            dailyCheckinMapper.updateById(existing);
        }
        return daily(userId);
    }

    @Transactional
    public Map<String, Object> updateToday(Long userId, List<Map<String, Object>> updates) {
        int updated = 0;
        for (Map<String, Object> update : updates) {
            Object idValue = update.get("taskId");
            Object statusValue = update.get("status");
            if (!(idValue instanceof Number idNumber) || statusValue == null) {
                continue;
            }
            PlanTask task = taskMapper.selectById(idNumber.longValue());
            if (task == null || !task.getUserId().equals(userId)) {
                continue;
            }
            String status = String.valueOf(statusValue);
            if (!"DONE".equals(status) && !"PENDING".equals(status)) {
                continue;
            }
            task.setStatus(status);
            task.setFinishAt("DONE".equals(status) ? java.time.LocalDateTime.now() : null);
            taskMapper.updateById(task);
            // 完成 REVIEW 任务时联动到期复习点，避免同一复习做两遍
            if ("DONE".equals(status) && "REVIEW".equals(task.getTaskType()) && task.getKpId() != null) {
                ReviewSchedule due = reviewScheduleMapper.selectOne(Wrappers.<ReviewSchedule>lambdaQuery()
                        .eq(ReviewSchedule::getUserId, userId)
                        .eq(ReviewSchedule::getKpId, task.getKpId())
                        .eq(ReviewSchedule::getStatus, "PENDING")
                        .orderByAsc(ReviewSchedule::getDueAt)
                        .last("LIMIT 1"));
                if (due != null) {
                    due.setStatus("DONE");
                    reviewScheduleMapper.updateById(due);
                }
            }
            updated++;
        }
        Map<String, Object> result = today(userId);
        result.put("updated", updated);
        return result;
    }

    /**
     * 错题自动进计划：交卷答错时，若今天还没有该考点的待完成任务，自动追加一个变式加练任务（今日上限 4 个）。
     */
    @Transactional
    public boolean ensureWrongTask(Long userId, Long kpId, Long questionId, String wrongType) {
        if (kpId == null) {
            return false;
        }
        LocalDate today = LocalDate.now();
        List<PlanTask> todayTasks = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .eq(PlanTask::getTaskDate, today));
        for (PlanTask task : todayTasks) {
            if ("PENDING".equals(task.getStatus()) && kpId.equals(task.getKpId())) {
                return false;
            }
        }
        if (todayTasks.size() >= 4) {
            return false;
        }
        StudyPlan plan = planMapper.selectOne(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getUserId, userId)
                .orderByDesc(StudyPlan::getVersion)
                .last("LIMIT 1"));
        if (plan == null) {
            return false;
        }
        PlanTask task = new PlanTask();
        task.setPlanId(plan.getId());
        task.setUserId(userId);
        task.setTaskDate(today);
        task.setTaskType("VARIANT_DRILL");
        task.setKpId(kpId);
        task.setQuestionIds(JsonUtils.toJson(List.of(questionId)));
        task.setEstMinutes(20);
        task.setWhy("刚做错的错题自动加练" + (wrongType == null ? "" : "（" + wrongType + "）"));
        task.setStatus("PENDING");
        taskMapper.insert(task);
        return true;
    }

    /**
     * 手动触发每日重排（API §3.8）：Redis 锁 lock:plan:rebalance:{uid} TTL 5min 拒绝并发。
     * AI 草案服务未接入时按规则模板降级：读近 3 日完成率与掌握度，重排今日任务并 study_plan.version + 1。
     */
    @Transactional
    public Map<String, Object> rebalance(Long userId) {
        String lockKey = "lock:plan:rebalance:" + userId;
        Boolean locked = redis.opsForValue().setIfAbsent(lockKey, "1", 5, TimeUnit.MINUTES);
        if (!Boolean.TRUE.equals(locked)) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "计划重排进行中，请稍后再试");
        }
        try {
            return doRebalance(userId);
        } finally {
            redis.delete(lockKey);
        }
    }

    private Map<String, Object> doRebalance(Long userId) {
        StudyPlan plan = planMapper.selectOne(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getUserId, userId)
                .orderByDesc(StudyPlan::getVersion)
                .last("LIMIT 1"));
        if (plan == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "还没有学习计划，请先完成新手诊断");
        }
        LocalDate today = LocalDate.now();
        UserProfile profile = profileMapper.selectById(userId);
        String examType = profile == null || profile.getExamType() == null ? "NUM1" : profile.getExamType();
        int dailyMinutes = profile == null || profile.getDailyMinutes() == null ? 90 : profile.getDailyMinutes();

        // 近 3 日完成率（不含今天）：低于 60% 视为过载，降载重排
        List<PlanTask> recent = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .between(PlanTask::getTaskDate, today.minusDays(3), today.minusDays(1)));
        long recentTotal = recent.size();
        long recentDone = recent.stream().filter(t -> "DONE".equals(t.getStatus())).count();
        BigDecimal completionRate = recentTotal == 0 ? BigDecimal.ONE
                : BigDecimal.valueOf(recentDone).divide(BigDecimal.valueOf(recentTotal), 2, RoundingMode.HALF_UP);
        boolean overloaded = recentTotal > 0 && completionRate.compareTo(OVERLOAD_THRESHOLD) < 0;

        // 今日任务：保留已完成，移除未完成的旧任务后重建
        List<PlanTask> todayTasks = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .eq(PlanTask::getTaskDate, today)
                .orderByAsc(PlanTask::getId));
        long keptDone = todayTasks.stream().filter(t -> "DONE".equals(t.getStatus())).count();
        for (PlanTask task : todayTasks) {
            if (!"DONE".equals(task.getStatus())) {
                taskMapper.deleteById(task.getId());
            }
        }

        // 每次重排生成新版本，保留历史便于对比
        StudyPlan newPlan = new StudyPlan();
        newPlan.setUserId(userId);
        newPlan.setStartDate(plan.getStartDate());
        newPlan.setEndDate(plan.getEndDate());
        newPlan.setGoalJson(plan.getGoalJson());
        newPlan.setVersion(plan.getVersion() + 1);
        planMapper.insert(newPlan);

        int maxNewTasks = overloaded ? TASKS_PER_DAY : TASKS_PER_DAY + 1;
        int target = (int) Math.max(0, maxNewTasks - keptDone);
        List<Map<String, Object>> added = new ArrayList<>();
        int movedCount = 0;

        // 1) 逾期未完成任务搬到今天（至少给新任务留 1 个名额）
        int moveLimit = Math.max(0, target - 1);
        if (moveLimit > 0) {
            List<PlanTask> overdue = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                    .eq(PlanTask::getUserId, userId)
                    .lt(PlanTask::getTaskDate, today)
                    .eq(PlanTask::getStatus, "PENDING")
                    .orderByDesc(PlanTask::getTaskDate)
                    .orderByAsc(PlanTask::getId)
                    .last("LIMIT " + moveLimit));
            for (PlanTask task : overdue) {
                task.setTaskDate(today);
                task.setPlanId(newPlan.getId());
                taskMapper.updateById(task);
                movedCount++;
                added.add(taskMap(task, kpName(task.getKpId())));
            }
        }

        int created = 0;
        // 2) 到期复习任务优先（REVIEW）
        long dueCount = reviewScheduleMapper.selectCount(Wrappers.<ReviewSchedule>lambdaQuery()
                .eq(ReviewSchedule::getUserId, userId)
                .eq(ReviewSchedule::getStatus, "PENDING")
                .le(ReviewSchedule::getDueAt, LocalDateTime.now()));
        if (dueCount > 0 && movedCount + created < target) {
            ReviewSchedule firstDue = reviewScheduleMapper.selectOne(Wrappers.<ReviewSchedule>lambdaQuery()
                    .eq(ReviewSchedule::getUserId, userId)
                    .eq(ReviewSchedule::getStatus, "PENDING")
                    .le(ReviewSchedule::getDueAt, LocalDateTime.now())
                    .orderByAsc(ReviewSchedule::getDueAt)
                    .last("LIMIT 1"));
            PlanTask task = new PlanTask();
            task.setPlanId(newPlan.getId());
            task.setUserId(userId);
            task.setTaskDate(today);
            task.setTaskType("REVIEW");
            task.setKpId(firstDue == null ? null : firstDue.getKpId());
            task.setEstMinutes(overloaded ? 15 : 20);
            task.setWhy("到期复习点优先");
            task.setStatus("PENDING");
            taskMapper.insert(task);
            created++;
            added.add(taskMap(task, kpName(task.getKpId())));
        }

        // 3) 最薄弱考点补漏/变式任务（VARIANT_DRILL）
        if (movedCount + created < target) {
            List<Map<String, Object>> weak = masteryMapper.selectWeakTop(userId, examMask(examType), 1);
            if (!weak.isEmpty()) {
                Object kpValue = weak.get(0).get("kpId");
                Long kpId = kpValue instanceof Number number ? number.longValue() : null;
                if (kpId != null) {
                    List<Question> questions = questionMapper.selectByKp(kpId, examType, null);
                    List<Long> ids = questions.stream().limit(3).map(Question::getId).toList();
                    PlanTask task = new PlanTask();
                    task.setPlanId(newPlan.getId());
                    task.setUserId(userId);
                    task.setTaskDate(today);
                    task.setTaskType("VARIANT_DRILL");
                    task.setKpId(kpId);
                    task.setQuestionIds(JsonUtils.toJson(ids));
                    task.setEstMinutes(overloaded ? 20 : Math.max(20, dailyMinutes / 3));
                    task.setWhy("最薄弱考点补漏");
                    task.setStatus("PENDING");
                    taskMapper.insert(task);
                    created++;
                    added.add(taskMap(task, kpName(kpId)));
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("planId", newPlan.getId());
        result.put("version", newPlan.getVersion());
        result.put("completionRate", completionRate);
        result.put("overloaded", overloaded);
        result.put("keptDone", keptDone);
        result.put("movedCount", movedCount);
        result.put("createdCount", created);
        result.put("added", added);
        result.put("message", overloaded
                ? "近 3 日完成率低于 60%，已降载重排今日任务（规则模板降级）"
                : "已按掌握度与到期复习重排今日任务（规则模板降级）");
        result.put("today", today(userId));
        return result;
    }

    /**
     * 计划历史版本，用于版本对比（API §3.8）。
     */
    public List<Map<String, Object>> history(Long userId) {
        List<StudyPlan> plans = planMapper.selectList(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getUserId, userId)
                .orderByDesc(StudyPlan::getVersion));
        List<Map<String, Object>> list = new ArrayList<>();
        int latestVersion = plans.isEmpty() ? -1 : plans.get(0).getVersion();
        for (StudyPlan plan : plans) {
            List<PlanTask> tasks = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                    .eq(PlanTask::getPlanId, plan.getId()));
            long done = tasks.stream().filter(t -> "DONE".equals(t.getStatus())).count();
            Set<String> types = new LinkedHashSet<>();
            for (PlanTask task : tasks) {
                if (task.getTaskType() != null) {
                    types.add(task.getTaskType());
                }
            }
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("planId", plan.getId());
            map.put("version", plan.getVersion());
            map.put("startDate", plan.getStartDate());
            map.put("endDate", plan.getEndDate());
            map.put("goal", plan.getGoalJson() == null ? null
                    : JsonUtils.parse(plan.getGoalJson(), new TypeReference<Map<String, Object>>() {
            }));
            map.put("createdAt", plan.getCreatedAt());
            map.put("taskCount", tasks.size());
            map.put("doneCount", done);
            map.put("pendingCount", tasks.size() - done);
            map.put("taskTypes", new ArrayList<>(types));
            map.put("current", plan.getVersion() == latestVersion);
            list.add(map);
        }
        return list;
    }

    /**
     * 每日自动重排：04:00 触发，仅在今日无任务 / 有逾期未完成任务 / 近 3 日完成率低于 60% 时重排。
     */
    @Scheduled(cron = "${app.plan.rebalance-cron:0 0 4 * * *}")
    public void scheduledRebalance() {
        List<StudyPlan> all = planMapper.selectList(Wrappers.<StudyPlan>lambdaQuery()
                .orderByAsc(StudyPlan::getUserId)
                .orderByDesc(StudyPlan::getVersion));
        Set<Long> userIds = new LinkedHashSet<>();
        for (StudyPlan plan : all) {
            userIds.add(plan.getUserId());
        }
        LocalDate today = LocalDate.now();
        for (Long userId : userIds) {
            try {
                if (!needsRebalance(userId, today)) {
                    continue;
                }
                rebalance(userId);
            } catch (Exception e) {
                log.warn("每日自动重排失败 userId={}：{}", userId, e.getMessage());
            }
        }
    }

    private boolean needsRebalance(Long userId, LocalDate today) {
        long todayCount = taskMapper.selectCount(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .eq(PlanTask::getTaskDate, today));
        if (todayCount == 0) {
            return true;
        }
        long overdue = taskMapper.selectCount(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .lt(PlanTask::getTaskDate, today)
                .eq(PlanTask::getStatus, "PENDING"));
        if (overdue > 0) {
            return true;
        }
        List<PlanTask> recent = taskMapper.selectList(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .between(PlanTask::getTaskDate, today.minusDays(3), today.minusDays(1)));
        if (recent.isEmpty()) {
            return false;
        }
        long done = recent.stream().filter(t -> "DONE".equals(t.getStatus())).count();
        return BigDecimal.valueOf(done).divide(BigDecimal.valueOf(recent.size()), 2, RoundingMode.HALF_UP)
                .compareTo(OVERLOAD_THRESHOLD) < 0;
    }

    private String kpName(Long kpId) {
        if (kpId == null) {
            return null;
        }
        KnowledgePoint kp = kpMapper.selectById(kpId);
        return kp == null ? null : kp.getName();
    }

    /**
     * 取 AI 生成的计划草案（API §3.8），不写正式表。
     */
    public Map<String, Object> draft(Long userId, Long draftId) {
        PlanDraft draft = requireOwnedDraft(userId, draftId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("draftId", draft.getId());
        data.put("status", draft.getStatus());
        data.put("trigger", draft.getTrigger());
        data.put("reason", draft.getReason());
        data.put("draft", draft.getDraftJson() == null ? null
                : JsonUtils.parse(draft.getDraftJson(), new TypeReference<Map<String, Object>>() {
        }));
        data.put("createdAt", draft.getCreatedAt());
        return data;
    }

    /**
     * interrupt 人工确认草案后落正式表：study_plan.version + 1，写入 plan_task，草案置 CONFIRMED。
     * 这是唯一把草案写进正式表的入口（API §3.8）。
     */
    @Transactional
    public Map<String, Object> confirmDraft(Long userId, Long draftId) {
        PlanDraft draft = requireOwnedDraft(userId, draftId);
        if (!"PENDING".equals(draft.getStatus())) {
            throw new BizException(ErrorCode.PLAN_DRAFT_INVALID, "草案已确认或已失效");
        }
        Map<String, Object> draftMap = draft.getDraftJson() == null ? null
                : JsonUtils.parse(draft.getDraftJson(), new TypeReference<Map<String, Object>>() {
        });
        Object weeklyRaw = draftMap == null ? null : draftMap.get("weeklyTasks");
        if (!(weeklyRaw instanceof List<?> weekly) || weekly.isEmpty()) {
            throw new BizException(ErrorCode.PLAN_DRAFT_INVALID, "草案没有可落库的任务");
        }
        StudyPlan latest = planMapper.selectOne(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getUserId, userId)
                .orderByDesc(StudyPlan::getVersion)
                .last("LIMIT 1"));
        LocalDate today = LocalDate.now();
        UserProfile profile = profileMapper.selectById(userId);
        String examType = profile == null || profile.getExamType() == null ? "NUM1" : profile.getExamType();

        StudyPlan newPlan = new StudyPlan();
        newPlan.setUserId(userId);
        newPlan.setStartDate(latest != null && latest.getStartDate() != null ? latest.getStartDate() : today);
        newPlan.setEndDate(latest != null && latest.getEndDate() != null ? latest.getEndDate() : today.plusDays(PLAN_DAYS - 1));
        newPlan.setGoalJson(latest != null && latest.getGoalJson() != null ? latest.getGoalJson()
                : JsonUtils.toJson(Map.of("examType", examType, "dailyMinutes",
                profile == null || profile.getDailyMinutes() == null ? 90 : profile.getDailyMinutes(),
                "source", "AI_DRAFT")));
        newPlan.setVersion(latest == null ? 1 : latest.getVersion() + 1);
        planMapper.insert(newPlan);

        // 新草案取代今天及以后未完成的旧任务，避免新旧叠加；已完成任务保留作历史
        taskMapper.delete(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .ge(PlanTask::getTaskDate, today)
                .eq(PlanTask::getStatus, "PENDING"));

        int created = 0;
        for (Object item : weekly) {
            if (!(item instanceof Map<?, ?> raw)) {
                continue;
            }
            LocalDate date;
            try {
                String dateText = String.valueOf(raw.get("date"));
                date = LocalDate.parse(dateText.substring(0, Math.min(10, dateText.length())));
            } catch (RuntimeException ex) {
                date = today;
            }
            PlanTask task = new PlanTask();
            task.setPlanId(newPlan.getId());
            task.setUserId(userId);
            task.setTaskDate(date);
            Object type = raw.get("taskType");
            task.setTaskType(type == null ? "KP_STUDY" : String.valueOf(type));
            Long kpId = null;
            if (raw.get("kpId") instanceof Number number) {
                kpId = number.longValue();
                task.setKpId(kpId);
            }
            Object est = raw.get("estMinutes");
            task.setEstMinutes(est instanceof Number number ? Math.max(10, number.intValue()) : 30);
            if (raw.get("why") != null) {
                String why = String.valueOf(raw.get("why"));
                task.setWhy(why.length() > 160 ? why.substring(0, 160) : why);
            }
            // 所有任务都挂上可做的题目：REVIEW 优先到期复习题，其余按考点取 3 题
            if (kpId != null) {
                List<Long> ids = new ArrayList<>();
                if ("REVIEW".equals(task.getTaskType())) {
                    List<ReviewSchedule> dueList = reviewScheduleMapper.selectList(Wrappers.<ReviewSchedule>lambdaQuery()
                            .eq(ReviewSchedule::getUserId, userId)
                            .eq(ReviewSchedule::getKpId, kpId)
                            .eq(ReviewSchedule::getStatus, "PENDING")
                            .orderByAsc(ReviewSchedule::getDueAt)
                            .last("LIMIT 3"));
                    for (ReviewSchedule rs : dueList) {
                        if (rs.getQuestionId() != null) {
                            ids.add(rs.getQuestionId());
                        }
                    }
                }
                if (ids.isEmpty()) {
                    List<Question> questions = questionMapper.selectByKp(kpId, examType, null);
                    ids = questions.stream().limit(3).map(Question::getId).toList();
                }
                task.setQuestionIds(JsonUtils.toJson(ids));
            }
            task.setStatus("PENDING");
            taskMapper.insert(task);
            created++;
        }
        draft.setStatus("CONFIRMED");
        draft.setPlanId(newPlan.getId());
        draftMapper.updateById(draft);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("draftId", draftId);
        result.put("status", "CONFIRMED");
        result.put("planId", newPlan.getId());
        result.put("version", newPlan.getVersion());
        result.put("taskCount", created);
        result.put("today", today(userId));
        return result;
    }

    private PlanDraft requireOwnedDraft(Long userId, Long draftId) {
        PlanDraft draft = draftMapper.selectById(draftId);
        if (draft == null) {
            throw new BizException(ErrorCode.PLAN_DRAFT_INVALID, "草案不存在");
        }
        if (!Objects.equals(draft.getUserId(), userId)) {
            throw new BizException(ErrorCode.FORBIDDEN_RESOURCE);
        }
        return draft;
    }

    private Map<String, Object> taskMap(PlanTask task, String kpName) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("taskId", task.getId());
        map.put("taskDate", task.getTaskDate());
        map.put("taskType", task.getTaskType());
        map.put("kpId", task.getKpId());
        map.put("kpName", kpName);
        map.put("questionIds", JsonUtils.parse(task.getQuestionIds(), new com.fasterxml.jackson.core.type.TypeReference<List<Long>>() {
        }));
        map.put("estMinutes", task.getEstMinutes());
        map.put("why", task.getWhy());
        map.put("status", task.getStatus());
        map.put("finishAt", task.getFinishAt());
        return map;
    }
}
