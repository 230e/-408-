package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kymath.common.JsonUtils;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.PlanTask;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.StudyPlan;
import com.kymath.domain.entity.UserProfile;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.PlanTaskMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.StudyPlanMapper;
import com.kymath.mapper.UserProfileMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 学习计划：确定性落库与今日任务读取。
 * 草案生成走 AI 服务（本期在后端范围外），这里只做「诊断后首次学习路径」与「今日任务」。
 */
@Service
public class PlanService {

    private static final int PLAN_DAYS = 7;
    private static final int TASKS_PER_DAY = 2;

    private final StudyPlanMapper planMapper;
    private final PlanTaskMapper taskMapper;
    private final KnowledgePointMapper kpMapper;
    private final QuestionMapper questionMapper;
    private final UserProfileMapper profileMapper;

    public PlanService(StudyPlanMapper planMapper, PlanTaskMapper taskMapper,
                       KnowledgePointMapper kpMapper, QuestionMapper questionMapper,
                       UserProfileMapper profileMapper) {
        this.planMapper = planMapper;
        this.taskMapper = taskMapper;
        this.kpMapper = kpMapper;
        this.questionMapper = questionMapper;
        this.profileMapper = profileMapper;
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

        Map<String, Object> week = new LinkedHashMap<>();
        week.put("from", monday);
        week.put("to", sunday);
        week.put("done", done);
        week.put("total", tasks.size());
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
            updated++;
        }
        Map<String, Object> result = today(userId);
        result.put("updated", updated);
        return result;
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
        map.put("status", task.getStatus());
        map.put("finishAt", task.getFinishAt());
        return map;
    }
}
