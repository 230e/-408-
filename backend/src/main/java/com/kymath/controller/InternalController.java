package com.kymath.controller;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.common.Result;
import com.kymath.config.AppProperties;
import com.kymath.domain.entity.AgentMemory;
import com.kymath.domain.entity.KnowledgeCard;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.Mastery;
import com.kymath.domain.entity.NoteExport;
import com.kymath.domain.entity.PlanTask;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.QuestionKp;
import com.kymath.domain.entity.ReviewSchedule;
import com.kymath.domain.entity.StudyPlan;
import com.kymath.domain.entity.UserProfile;
import com.kymath.domain.entity.WrongBook;
import com.kymath.mapper.AgentMemoryMapper;
import com.kymath.mapper.KnowledgeCardMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.KpClosureMapper;
import com.kymath.mapper.MasteryMapper;
import com.kymath.mapper.NoteExportMapper;
import com.kymath.mapper.PlanTaskMapper;
import com.kymath.mapper.QuestionKpMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.ReviewScheduleMapper;
import com.kymath.mapper.StudyPlanMapper;
import com.kymath.mapper.UserProfileMapper;
import com.kymath.mapper.WrongBookMapper;
import com.kymath.service.PlanService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 内部接口（API §3.11 / §6）：仅容器网络可达（Nginx deny all），需 X-Internal-Token。
 * ai → app：学情快照、按 id 取题、考点前置闭包、agent 回流（唯一写入口）。
 */
@RestController
@RequestMapping("/api/internal")
public class InternalController {

    private static final Set<String> KNOWN_ACTIONS = Set.of(
            "ADD_WRONG_BOOK", "ADD_REVIEW", "ADD_PLAN_TASK", "UPSERT_MEMORY",
            "SAVE_KNOWLEDGE_CARD", "EXPORT_NOTES", "UPDATE_STUDY_PLAN", "GENERATE_VARIANT");

    private final AppProperties props;
    private final MasteryMapper masteryMapper;
    private final KnowledgePointMapper kpMapper;
    private final KpClosureMapper kpClosureMapper;
    private final UserProfileMapper profileMapper;
    private final QuestionMapper questionMapper;
    private final QuestionKpMapper questionKpMapper;
    private final WrongBookMapper wrongBookMapper;
    private final ReviewScheduleMapper reviewMapper;
    private final PlanTaskMapper planTaskMapper;
    private final StudyPlanMapper planMapper;
    private final KnowledgeCardMapper cardMapper;
    private final NoteExportMapper noteExportMapper;
    private final AgentMemoryMapper memoryMapper;
    private final PlanService planService;

    public InternalController(AppProperties props, MasteryMapper masteryMapper, KnowledgePointMapper kpMapper,
                              KpClosureMapper kpClosureMapper, UserProfileMapper profileMapper,
                              QuestionMapper questionMapper, QuestionKpMapper questionKpMapper,
                              WrongBookMapper wrongBookMapper, ReviewScheduleMapper reviewMapper,
                              PlanTaskMapper planTaskMapper, StudyPlanMapper planMapper,
                              KnowledgeCardMapper cardMapper, NoteExportMapper noteExportMapper,
                              AgentMemoryMapper memoryMapper, PlanService planService) {
        this.props = props;
        this.masteryMapper = masteryMapper;
        this.kpMapper = kpMapper;
        this.kpClosureMapper = kpClosureMapper;
        this.profileMapper = profileMapper;
        this.questionMapper = questionMapper;
        this.questionKpMapper = questionKpMapper;
        this.wrongBookMapper = wrongBookMapper;
        this.reviewMapper = reviewMapper;
        this.planTaskMapper = planTaskMapper;
        this.planMapper = planMapper;
        this.cardMapper = cardMapper;
        this.noteExportMapper = noteExportMapper;
        this.memoryMapper = memoryMapper;
        this.planService = planService;
    }

    private void requireInternal(String token) {
        if (token == null || !token.equals(props.getAi().getInternalToken())) {
            throw new BizException(ErrorCode.FORBIDDEN_ROLE, "内部调用令牌无效");
        }
    }

    /** 学情快照（供 AI context_build）：单考点掌握度 + 薄弱 Top5 + 到期复习 + 前置闭包。 */
    @GetMapping("/mastery-snapshot")
    public Result<Map<String, Object>> masterySnapshot(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestParam Long userId,
            @RequestParam(required = false) Long kpId) {
        requireInternal(token);
        UserProfile profile = profileMapper.selectById(userId);
        String examType = profile == null || profile.getExamType() == null ? "NUM1" : profile.getExamType();
        int mask = PlanService.examMask(examType);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", userId);
        data.put("examType", examType);
        data.put("targetScore", profile == null ? null : profile.getTargetScore());
        data.put("examDate", profile == null || profile.getExamDate() == null ? null : profile.getExamDate().toString());
        if (kpId != null) {
            Mastery m = masteryMapper.selectOne(userId, kpId);
            KnowledgePoint kp = kpMapper.selectById(kpId);
            Map<String, Object> snap = new LinkedHashMap<>();
            snap.put("kpId", kpId);
            snap.put("kpName", kp == null ? null : kp.getName());
            snap.put("p", m == null ? null : m.getP());
            snap.put("level", m == null ? null : m.getLevel());
            snap.put("attemptCount", m == null ? null : m.getAttemptCount());
            snap.put("correctCount", m == null ? null : m.getCorrectCount());
            snap.put("lastReviewAt", m == null ? null : m.getLastReviewAt());
            snap.put("reviewStage", m == null ? null : m.getReviewStage());
            data.put("snapshot", snap);
            data.put("closure", kpClosureMapper.selectAncestors(kpId, 3));
        } else {
            data.put("closure", List.of());
        }
        data.put("weakTop", masteryMapper.selectWeakTop(userId, mask, 5));
        data.put("dueReviews", masteryMapper.countDueReview(userId, LocalDateTime.now()));
        return Result.ok(data);
    }

    /** 按 id 批量取标准答案与解析（引用溯源），最多 50 条。 */
    @GetMapping("/questions/by-ids")
    public Result<List<Map<String, Object>>> questionsByIds(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestParam String ids) {
        requireInternal(token);
        List<Map<String, Object>> list = new ArrayList<>();
        String[] parts = ids == null ? new String[0] : ids.split(",");
        int count = 0;
        for (String part : parts) {
            if (part == null || part.isBlank() || count >= 50) {
                continue;
            }
            long id;
            try {
                id = Long.parseLong(part.trim());
            } catch (NumberFormatException ex) {
                continue;
            }
            Question q = questionMapper.selectById(id);
            if (q == null) {
                continue;
            }
            count++;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", q.getId());
            item.put("sourceCode", q.getSourceCode());
            item.put("examType", q.getExamType());
            item.put("year", q.getYear());
            item.put("qNo", q.getQNo());
            item.put("qType", q.getQType());
            item.put("stem", q.getStem());
            item.put("answer", q.getAnswer());
            item.put("analysis", q.getAnalysis() == null ? null
                    : JsonUtils.parse(q.getAnalysis(), new TypeReference<Map<String, Object>>() {
            }));
            List<QuestionKp> links = questionKpMapper.selectList(Wrappers.<QuestionKp>lambdaQuery()
                    .eq(QuestionKp::getQuestionId, id));
            item.put("kpIds", links.stream().map(QuestionKp::getKpId).toList());
            list.add(item);
        }
        return Result.ok(list);
    }

    /** 考点前置依赖闭包（沿 kp_closure 上溯，最多 maxDepth 层）。 */
    @GetMapping("/kp/closure")
    public Result<Map<String, Object>> kpClosure(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestParam Long kpId,
            @RequestParam(defaultValue = "3") int maxDepth) {
        requireInternal(token);
        KnowledgePoint kp = kpMapper.selectById(kpId);
        if (kp == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "考点不存在");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("kpId", kpId);
        data.put("kpName", kp.getName());
        data.put("path", kp.getPath());
        data.put("maxDepth", maxDepth);
        data.put("ancestors", kpClosureMapper.selectAncestors(kpId, Math.max(1, Math.min(6, maxDepth))));
        return Result.ok(data);
    }

    /**
     * AI 回流唯一出口（API §6）：actions 逐条分发，未知 type 整体拒绝 1001；
     * 单条业务失败进 rejected[]，不影响其他动作。
     */
    @PostMapping("/agent/feedback")
    @Transactional
    public Result<Map<String, Object>> agentFeedback(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestBody Map<String, Object> body) {
        requireInternal(token);
        if (!(body.get("userId") instanceof Number uidNumber)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "userId 缺失");
        }
        long userId = uidNumber.longValue();
        if (!(body.get("actions") instanceof List<?> actions)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "actions 缺失");
        }
        for (Object item : actions) {
            if (!(item instanceof Map<?, ?> action) || action.get("type") == null
                    || !KNOWN_ACTIONS.contains(String.valueOf(action.get("type")))) {
                throw new BizException(ErrorCode.PARAM_INVALID, "未知的 action type");
            }
        }
        List<Map<String, Object>> applied = new ArrayList<>();
        List<Map<String, Object>> rejected = new ArrayList<>();
        for (Object item : actions) {
            Map<?, ?> action = (Map<?, ?>) item;
            String type = String.valueOf(action.get("type"));
            try {
                switch (type) {
                    case "ADD_WRONG_BOOK" -> applied.add(addWrongBook(userId, action));
                    case "ADD_REVIEW" -> applied.add(addReview(userId, action));
                    case "ADD_PLAN_TASK" -> applied.add(addPlanTask(userId, action));
                    case "UPSERT_MEMORY" -> applied.add(upsertMemory(userId, action));
                    case "SAVE_KNOWLEDGE_CARD" -> applied.add(saveKnowledgeCard(userId, action));
                    case "EXPORT_NOTES" -> applied.add(exportNotes(userId, action));
                    case "UPDATE_STUDY_PLAN" -> applied.add(updateStudyPlan(userId, action));
                    default -> rejected.add(reject(type, "GENERATE_VARIANT 建设中：需 AI 生成后经 Java 校验入库"));
                }
            } catch (BizException ex) {
                rejected.add(reject(type, ex.getMessage()));
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("applied", applied);
        data.put("rejected", rejected);
        return Result.ok(data);
    }

    private static Map<String, Object> reject(String type, String reason) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", type);
        item.put("reason", reason);
        return item;
    }

    private static Long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private Map<String, Object> addWrongBook(long userId, Map<?, ?> action) {
        Long questionId = asLong(action.get("questionId"));
        if (questionId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "questionId 缺失");
        }
        WrongBook existing = wrongBookMapper.selectOne(Wrappers.<WrongBook>lambdaQuery()
                .eq(WrongBook::getUserId, userId)
                .eq(WrongBook::getQuestionId, questionId)
                .last("LIMIT 1"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "ADD_WRONG_BOOK");
        if (existing != null) {
            existing.setLastWrongAt(LocalDateTime.now());
            wrongBookMapper.updateById(existing);
            result.put("id", existing.getId());
            result.put("existed", true);
            return result;
        }
        WrongBook book = new WrongBook();
        book.setUserId(userId);
        book.setQuestionId(questionId);
        book.setKpId(asLong(action.get("kpId")));
        book.setWrongType(action.get("wrongType") == null ? "CONCEPT" : String.valueOf(action.get("wrongType")));
        book.setReviewCount(0);
        book.setCleared(0);
        book.setLastWrongAt(LocalDateTime.now());
        book.setCreatedAt(LocalDateTime.now());
        wrongBookMapper.insert(book);
        result.put("id", book.getId());
        result.put("existed", false);
        return result;
    }

    private Map<String, Object> addReview(long userId, Map<?, ?> action) {
        Long kpId = asLong(action.get("kpId"));
        if (kpId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "kpId 缺失");
        }
        List<Integer> stages = new ArrayList<>();
        if (action.get("stages") instanceof List<?> raw) {
            for (Object s : raw) {
                if (s instanceof Number n) {
                    stages.add(n.intValue());
                }
            }
        }
        if (stages.isEmpty()) {
            stages = List.of(1, 3, 7, 15);
        }
        Long questionId = asLong(action.get("questionId"));
        int created = 0;
        LocalDateTime now = LocalDateTime.now();
        for (Integer stage : stages) {
            Long exists = reviewMapper.selectCount(Wrappers.<ReviewSchedule>lambdaQuery()
                    .eq(ReviewSchedule::getUserId, userId)
                    .eq(ReviewSchedule::getKpId, kpId)
                    .eq(ReviewSchedule::getStage, stage));
            if (exists != null && exists > 0) {
                continue;
            }
            ReviewSchedule schedule = new ReviewSchedule();
            schedule.setUserId(userId);
            schedule.setKpId(kpId);
            schedule.setQuestionId(questionId);
            schedule.setStage(stage);
            schedule.setDueAt(now.plusDays(stage));
            schedule.setStatus("PENDING");
            reviewMapper.insert(schedule);
            created++;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "ADD_REVIEW");
        result.put("kpId", kpId);
        result.put("created", created);
        return result;
    }

    private Map<String, Object> addPlanTask(long userId, Map<?, ?> action) {
        Long kpId = asLong(action.get("kpId"));
        String taskType = action.get("taskType") == null ? "KP_STUDY" : String.valueOf(action.get("taskType"));
        int count = action.get("count") instanceof Number n ? Math.max(1, Math.min(5, n.intValue())) : 1;
        StudyPlan plan = planMapper.selectOne(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getUserId, userId)
                .orderByDesc(StudyPlan::getVersion)
                .last("LIMIT 1"));
        if (plan == null) {
            throw new BizException(ErrorCode.PLAN_DRAFT_INVALID, "尚无学习计划，无法追加任务");
        }
        LocalDate today = LocalDate.now();
        Long exists = planTaskMapper.selectCount(Wrappers.<PlanTask>lambdaQuery()
                .eq(PlanTask::getUserId, userId)
                .eq(PlanTask::getTaskDate, today)
                .eq(PlanTask::getTaskType, taskType)
                .eq(kpId != null, PlanTask::getKpId, kpId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "ADD_PLAN_TASK");
        if (exists != null && exists > 0) {
            result.put("created", 0);
            result.put("existed", true);
            return result;
        }
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            PlanTask task = new PlanTask();
            task.setPlanId(plan.getId());
            task.setUserId(userId);
            task.setTaskDate(today);
            task.setTaskType(taskType);
            task.setKpId(kpId);
            task.setEstMinutes(30);
            task.setStatus("PENDING");
            planTaskMapper.insert(task);
            ids.add(task.getId());
        }
        result.put("created", count);
        result.put("taskIds", ids);
        return result;
    }

    private Map<String, Object> upsertMemory(long userId, Map<?, ?> action) {
        String kind = action.get("kind") == null ? "FACT" : String.valueOf(action.get("kind"));
        String content = action.get("content") == null ? "" : String.valueOf(action.get("content")).trim();
        if (content.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "content 缺失");
        }
        AgentMemory existing = memoryMapper.selectOne(Wrappers.<AgentMemory>lambdaQuery()
                .eq(AgentMemory::getUserId, userId)
                .eq(AgentMemory::getKind, kind)
                .eq(AgentMemory::getContent, content)
                .last("LIMIT 1"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "UPSERT_MEMORY");
        if (existing != null) {
            result.put("id", existing.getId());
            result.put("existed", true);
            return result;
        }
        AgentMemory memory = new AgentMemory();
        memory.setUserId(userId);
        memory.setKind(kind);
        memory.setContent(content);
        memory.setCreatedAt(LocalDateTime.now());
        memoryMapper.insert(memory);
        result.put("id", memory.getId());
        result.put("existed", false);
        return result;
    }

    private Map<String, Object> saveKnowledgeCard(long userId, Map<?, ?> action) {
        Map<?, ?> payload = action.get("noteExport") instanceof Map<?, ?> m ? m : action;
        String title = payload.get("title") == null ? "AI 学习笔记" : String.valueOf(payload.get("title"));
        String content = payload.get("content") == null ? "" : String.valueOf(payload.get("content"));
        if (content.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "content 缺失");
        }
        KnowledgeCard card = new KnowledgeCard();
        card.setUserId(userId);
        card.setKpId(asLong(payload.get("kpId")));
        card.setTitle(title.length() > 120 ? title.substring(0, 120) : title);
        card.setContent(content);
        card.setSource("AI");
        card.setCreatedAt(LocalDateTime.now());
        cardMapper.insert(card);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "SAVE_KNOWLEDGE_CARD");
        result.put("id", card.getId());
        return result;
    }

    private Map<String, Object> exportNotes(long userId, Map<?, ?> action) {
        Map<?, ?> spec = action.get("exportSpec") instanceof Map<?, ?> m ? m : action;
        String content = spec.get("content") == null ? "" : String.valueOf(spec.get("content"));
        if (content.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "content 缺失");
        }
        NoteExport note = new NoteExport();
        note.setUserId(userId);
        note.setKpId(asLong(spec.get("kpId")));
        note.setSessionId(asLong(spec.get("sessionId")));
        String format = spec.get("format") != null ? String.valueOf(spec.get("format"))
                : (action.get("format") != null ? String.valueOf(action.get("format")) : "MARKDOWN");
        note.setExportType(format);
        String title = spec.get("title") == null ? "AI 导出笔记" : String.valueOf(spec.get("title"));
        note.setTitle(title.length() > 120 ? title.substring(0, 120) : title);
        note.setContent(content);
        note.setCitations(spec.get("citations") == null ? "[]" : String.valueOf(spec.get("citations")));
        note.setIndexed(0);
        note.setCreatedAt(LocalDateTime.now());
        noteExportMapper.insert(note);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "EXPORT_NOTES");
        result.put("id", note.getId());
        return result;
    }

    private Map<String, Object> updateStudyPlan(long userId, Map<?, ?> action) {
        Long draftId = asLong(action.get("planDraftId"));
        if (draftId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "planDraftId 缺失");
        }
        Map<String, Object> confirmed = planService.confirmDraft(userId, draftId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "UPDATE_STUDY_PLAN");
        result.put("planId", confirmed.get("planId"));
        result.put("version", confirmed.get("version"));
        result.put("taskCount", confirmed.get("taskCount"));
        return result;
    }
}
