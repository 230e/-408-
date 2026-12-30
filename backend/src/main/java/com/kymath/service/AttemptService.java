package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.common.LatexUtils;
import com.kymath.config.AppProperties;
import com.kymath.domain.entity.Attempt;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.Mastery;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.ReviewSchedule;
import com.kymath.domain.entity.WrongBook;
import com.kymath.dto.attempt.AttemptRequest;
import com.kymath.dto.attempt.StepResult;
import com.kymath.dto.attempt.StepResultRequest;
import com.kymath.mapper.AttemptMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.MasteryMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.ReviewScheduleMapper;
import com.kymath.mapper.WrongBookMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 唯一判分入口（API §3.5）：规则判分 / 分步确定性校验 → 错因归类 → BKT → nextAction → 写 attempt。
 * 整条链零 LLM；question.answer 是唯一标准答案，客户端传入的 correct / verified 一律忽略。
 */
@Service
public class AttemptService {

    private static final Logger log = LoggerFactory.getLogger(AttemptService.class);
    private static final String IDEM_PREFIX = "idem:attempt:";

    private final QuestionMapper questionMapper;
    private final AttemptMapper attemptMapper;
    private final MasteryMapper masteryMapper;
    private final KnowledgePointMapper kpMapper;
    private final WrongBookMapper wrongBookMapper;
    private final ReviewScheduleMapper reviewMapper;
    private final MasteryEngine masteryEngine;
    private final GradingRules rules;
    private final RecommendService recommendService;
    private final PlanService planService;
    private final StringRedisTemplate redis;
    private final AppProperties props;

    public AttemptService(QuestionMapper questionMapper, AttemptMapper attemptMapper, MasteryMapper masteryMapper,
                          KnowledgePointMapper kpMapper, WrongBookMapper wrongBookMapper,
                          ReviewScheduleMapper reviewMapper, MasteryEngine masteryEngine, GradingRules rules,
                          RecommendService recommendService, PlanService planService,
                          StringRedisTemplate redis, AppProperties props) {
        this.questionMapper = questionMapper;
        this.attemptMapper = attemptMapper;
        this.masteryMapper = masteryMapper;
        this.kpMapper = kpMapper;
        this.wrongBookMapper = wrongBookMapper;
        this.reviewMapper = reviewMapper;
        this.masteryEngine = masteryEngine;
        this.rules = rules;
        this.recommendService = recommendService;
        this.planService = planService;
        this.redis = redis;
        this.props = props;
    }

    public record Outcome(Map<String, Object> data, boolean replay) {
    }

    @Transactional
    public Outcome submit(Long userId, String idemKey, AttemptRequest request) {
        String key = IDEM_PREFIX + userId + ":" + request.questionId() + ":" + idemKey;
        String contentHash = contentHash(request);
        Duration ttl = Duration.ofSeconds(props.getIdempotency().getAttemptTtlSeconds());
        String initial = JsonUtils.toJson(Map.of("hash", contentHash, "done", false));

        Boolean acquired = redis.opsForValue().setIfAbsent(key, initial, ttl);
        if (!Boolean.TRUE.equals(acquired)) {
            return waitForFirstResult(key, contentHash);
        }
        try {
            Map<String, Object> data = doSubmit(userId, request);
            Map<String, Object> cached = new LinkedHashMap<>();
            cached.put("hash", contentHash);
            cached.put("done", true);
            cached.put("data", data);
            redis.opsForValue().set(key, JsonUtils.toJson(cached), ttl);
            return new Outcome(data, false);
        } catch (RuntimeException ex) {
            redis.delete(key);
            throw ex;
        }
    }

    /**
     * 并发命中：轮询首次结果最多 500ms；同 hash 返回首次 200 + replay，异 hash → 4003，超时 → 1003。
     */
    private Outcome waitForFirstResult(String key, String contentHash) {
        long deadline = System.currentTimeMillis() + props.getIdempotency().getWaitTimeoutMs();
        while (System.currentTimeMillis() < deadline) {
            String value = redis.opsForValue().get(key);
            if (value == null) {
                throw new BizException(ErrorCode.STATE_CONFLICT, "幂等键状态丢失，请重试");
            }
            Map<String, Object> cached = JsonUtils.parse(value, new TypeReference<Map<String, Object>>() {
            });
            if (cached != null && Boolean.TRUE.equals(cached.get("done"))) {
                if (!contentHash.equals(cached.get("hash"))) {
                    throw new BizException(ErrorCode.IDEMPOTENT_CONFLICT);
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> data = (Map<String, Object>) cached.get("data");
                return new Outcome(data, true);
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new BizException(ErrorCode.STATE_CONFLICT, "同一幂等键仍在处理中，请稍后重试");
    }

    private Map<String, Object> doSubmit(Long userId, AttemptRequest request) {
        Question question = questionMapper.selectById(request.questionId());
        if (question == null) {
            throw new BizException(ErrorCode.QUESTION_NOT_FOUND);
        }

        boolean objective = question.getQType() != null && question.getQType() != 3;
        Integer correct;
        BigDecimal stepPassRate = null;
        Integer stuckStepNo = null;
        List<StepResult> stepResults = null;
        boolean observation;

        if (objective) {
            if (request.answer() == null || request.answer().isBlank()) {
                throw new BizException(ErrorCode.PARAM_INVALID, "客观题 answer 必填");
            }
            boolean ok = LatexUtils.normalizeAnswer(request.answer())
                    .equalsIgnoreCase(LatexUtils.normalizeAnswer(question.getAnswer()));
            correct = ok ? 1 : 0;
            observation = ok;
        } else {
            if (request.selfRating() == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "大题 selfRating 必填");
            }
            if (request.stepResults() == null || request.stepResults().isEmpty()) {
                throw new BizException(ErrorCode.STEP_INVALID, "大题 stepResults 必填");
            }
            Map<Integer, String> expectedSteps = expectedKeyExpressions(question);
            stepResults = verifySteps(request.stepResults(), expectedSteps);
            int verifiedOk = (int) stepResults.stream().filter(s -> Boolean.TRUE.equals(s.getVerified())).count();
            int denominator = Math.max(expectedSteps.size(), stepResults.size());
            double passRate = denominator == 0 ? 0 : verifiedOk * 1.0 / denominator;
            stepPassRate = BigDecimal.valueOf(passRate).setScale(3, RoundingMode.HALF_UP);
            stuckStepNo = stepResults.stream()
                    .filter(s -> !"OK".equals(s.getSelfRate()))
                    .map(StepResult::getSeq)
                    .min(Comparator.naturalOrder())
                    .orElse(null);
            correct = null;
            observation = passRate >= masteryEngine.theta();
        }

        List<Long> kpIds = questionMapper.selectKpIds(question.getId());
        if (kpIds.isEmpty()) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "题目未挂载考点，无法更新掌握度");
        }
        Long primaryKp = kpIds.get(0);

        Mastery existing = masteryMapper.selectOne(userId, primaryKp);
        double pBefore = existing == null ? masteryEngine.initial() : existing.getP().doubleValue();
        long daysSinceReview = existing == null || existing.getLastReviewAt() == null
                ? 0 : ChronoUnit.DAYS.between(existing.getLastReviewAt(), LocalDateTime.now());
        double pAfter = masteryEngine.update(pBefore, observation, daysSinceReview);

        String wrongType = rules.classifyWrong(question.getQType(), observation, request.costMs(),
                request.selfRating(), stuckStepNo, pBefore, daysSinceReview);
        long dueReview = masteryMapper.countDueReview(userId, LocalDateTime.now());
        String nextAction = rules.nextAction(question.getQType(), observation, wrongType, pAfter, daysSinceReview, dueReview > 0);

        Attempt attempt = new Attempt();
        attempt.setUserId(userId);
        attempt.setQuestionId(question.getId());
        attempt.setCorrect(correct);
        attempt.setCostMs(request.costMs());
        attempt.setWrongType(wrongType);
        attempt.setSelfRating(request.selfRating());
        attempt.setAnswerSnapshot(request.answer());
        attempt.setStepResults(stepResults == null ? null : JsonUtils.toJson(toSnakeCase(stepResults)));
        attempt.setStepPassRate(stepPassRate);
        attempt.setStuckStepNo(stuckStepNo);
        attempt.setNextAction(nextAction);
        attemptMapper.insert(attempt);

        List<String> actionSummary = new ArrayList<>();
        if (!observation) {
            upsertWrongBook(userId, question.getId(), wrongType, primaryKp);
            actionSummary.add("已加入错题本");
            if (ensureReviewTask(userId, primaryKp, question.getId(), existing)) {
                actionSummary.add("已排入 " + masteryEngine.reviewIntervals().get(0) + " 天后复习");
            }
            if (planService.ensureWrongTask(userId, primaryKp, question.getId(), wrongType)) {
                actionSummary.add("已自动排入今日计划（错题加练）");
            }
        }

        Mastery mastery = new Mastery();
        mastery.setUserId(userId);
        mastery.setKpId(primaryKp);
        mastery.setP(masteryEngine.scale(pAfter));
        mastery.setLevel(masteryEngine.level(pAfter));
        mastery.setCorrectCount((existing == null ? 0 : existing.getCorrectCount()) + (observation ? 1 : 0));
        mastery.setAttemptCount((existing == null ? 0 : existing.getAttemptCount()) + 1);
        mastery.setLastReviewAt(LocalDateTime.now());
        mastery.setReviewStage(existing == null ? 0 : existing.getReviewStage());
        masteryMapper.upsert(mastery);
        if (observation && pAfter >= 0.75) {
            actionSummary.add("掌握度已提升，可进入更高难度");
        }
        Long recommendLogId = writeRecommendLog(userId, question, primaryKp, pBefore, pAfter,
                daysSinceReview, nextAction, wrongType, dueReview > 0);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("attemptId", attempt.getId());
        data.put("questionId", question.getId());
        data.put("correct", correct);
        data.put("stepPassRate", stepPassRate);
        data.put("stuckStepNo", stuckStepNo);
        data.put("stepResults", stepResults);
        data.put("wrongType", wrongType);
        data.put("nextAction", nextAction);
        data.put("mastery", masteryMap(primaryKp, pBefore, pAfter));
        data.put("actionSummary", actionSummary);
        data.put("recommendLogId", recommendLogId);
        data.put("askAgentPayload", askAgentPayload(question.getId(), primaryKp, attempt.getId(),
                stuckStepNo, stepPassRate, request.entryPoint()));
        log.info("作答判分 user={} question={} observation={} pAfter={} nextAction={}",
                userId, question.getId(), observation, String.format("%.4f", pAfter), nextAction);
        return data;
    }

    private List<StepResult> verifySteps(List<StepResultRequest> requests, Map<Integer, String> expectedSteps) {
        Map<Integer, StepResultRequest> seen = new HashMap<>();
        for (StepResultRequest req : requests) {
            if (req.seq() == null || !expectedSteps.containsKey(req.seq())) {
                throw new BizException(ErrorCode.STEP_INVALID, "seq=" + req.seq() + " 不在本题解析步骤中");
            }
            if (seen.put(req.seq(), req) != null) {
                throw new BizException(ErrorCode.STEP_INVALID, "seq=" + req.seq() + " 重复");
            }
        }
        List<StepResult> results = new ArrayList<>();
        for (StepResultRequest req : requests) {
            Boolean verified;
            if (!"OK".equals(req.selfRate())) {
                verified = false;
            } else if (req.keyExpr() == null || req.keyExpr().isBlank()) {
                verified = null;
            } else if (LatexUtils.isObviouslyInvalid(req.keyExpr())) {
                throw new BizException(ErrorCode.KEY_EXPR_INVALID, "第 " + req.seq() + " 步关键结论 LaTeX 非法");
            } else {
                String expected = expectedSteps.get(req.seq());
                verified = expected == null || expected.isBlank() ? null : LatexUtils.equivalent(req.keyExpr(), expected);
            }
            results.add(new StepResult(req.seq(), req.selfRate(), req.keyExpr(), verified));
        }
        return results;
    }

    /**
     * 解析 analysis.steps[].keyExpression（人工预标，不由 LLM 生成）。
     */
    private Map<Integer, String> expectedKeyExpressions(Question question) {
        Map<Integer, String> map = new LinkedHashMap<>();
        if (question.getAnalysis() == null || question.getAnalysis().isBlank()) {
            return map;
        }
        Map<String, Object> analysis = JsonUtils.parse(question.getAnalysis(), new TypeReference<Map<String, Object>>() {
        });
        if (analysis == null || !(analysis.get("steps") instanceof List<?> steps)) {
            return map;
        }
        for (Object item : steps) {
            if (item instanceof Map<?, ?> step) {
                Object seq = step.get("seq");
                Object keyExpression = step.get("keyExpression");
                if (seq instanceof Number number) {
                    map.put(number.intValue(), keyExpression == null ? null : String.valueOf(keyExpression));
                }
            }
        }
        return map;
    }

    private void upsertWrongBook(Long userId, Long questionId, String wrongType, Long kpId) {
        WrongBook existing = wrongBookMapper.selectOne(Wrappers.<WrongBook>lambdaQuery()
                .eq(WrongBook::getUserId, userId)
                .eq(WrongBook::getQuestionId, questionId));
        if (existing == null) {
            WrongBook wrongBook = new WrongBook();
            wrongBook.setUserId(userId);
            wrongBook.setQuestionId(questionId);
            wrongBook.setWrongType(wrongType);
            wrongBook.setKpId(kpId);
            wrongBook.setReviewCount(0);
            wrongBook.setCleared(0);
            wrongBook.setLastWrongAt(LocalDateTime.now());
            wrongBookMapper.insert(wrongBook);
        } else {
            existing.setWrongType(wrongType);
            existing.setKpId(kpId);
            existing.setCleared(0);
            existing.setLastWrongAt(LocalDateTime.now());
            wrongBookMapper.updateById(existing);
        }
    }

    /**
     * 艾宾浩斯：第 1/3/7/15 天复习点；同一题只保留一条 PENDING。
     */
    private boolean ensureReviewTask(Long userId, Long kpId, Long questionId, Mastery existing) {
        Long pending = reviewMapper.selectCount(Wrappers.<ReviewSchedule>lambdaQuery()
                .eq(ReviewSchedule::getUserId, userId)
                .eq(ReviewSchedule::getQuestionId, questionId)
                .eq(ReviewSchedule::getStatus, "PENDING"));
        if (pending != null && pending > 0) {
            return false;
        }
        List<Integer> intervals = masteryEngine.reviewIntervals();
        int stage = existing == null || existing.getReviewStage() == null ? 0 : existing.getReviewStage();
        int days = intervals.get(Math.min(stage, intervals.size() - 1));
        ReviewSchedule schedule = new ReviewSchedule();
        schedule.setUserId(userId);
        schedule.setKpId(kpId);
        schedule.setQuestionId(questionId);
        schedule.setDueAt(LocalDateTime.now().plusDays(days));
        schedule.setStage(stage);
        schedule.setStatus("PENDING");
        reviewMapper.insert(schedule);
        return true;
    }

    /**
     * 可解释推荐留痕（设计 §3.6.18）：reasonJson 的数值全部来自本次确定性计算，LLM 不得改写。
     */
    private Long writeRecommendLog(Long userId, Question question, Long kpId, double pBefore, double pAfter,
                                   long daysSinceReview, String nextAction, String wrongType, boolean reviewDue) {
        KnowledgePoint kp = kpMapper.selectById(kpId);
        Map<String, Object> wrongTypeDist = new LinkedHashMap<>();
        for (Map<String, Object> row : attemptMapper.selectWrongTypeDistByKp(userId, kpId)) {
            Object type = row.get("wrongType");
            Object cnt = row.get("cnt");
            if (type != null && cnt instanceof Number number) {
                wrongTypeDist.put(String.valueOf(type), number.intValue());
            }
        }
        String ruleCode = ruleCodeOf(nextAction, wrongType, reviewDue);
        List<String> citations = question.getSourceCode() == null
                ? List.of() : List.of(question.getSourceCode());
        Map<String, Object> reason = new LinkedHashMap<>();
        reason.put("action", nextAction);
        reason.put("kpId", kpId);
        reason.put("kpName", kp == null ? null : kp.getName());
        reason.put("pBefore", masteryEngine.scale(pBefore));
        reason.put("pAfter", masteryEngine.scale(pAfter));
        reason.put("daysSinceReview", daysSinceReview);
        reason.put("examFrequency", kp == null ? null : kp.getExamFrequency());
        reason.put("wrongTypeDist", wrongTypeDist);
        reason.put("ruleCode", ruleCode);
        reason.put("citations", citations);
        return recommendService.log(userId, nextAction, kpId, ruleCode, reason, citations);
    }

    private String ruleCodeOf(String nextAction, String wrongType, boolean reviewDue) {
        return switch (nextAction) {
            case GradingRules.ANTI_FORGET_REVIEW ->
                    GradingRules.DECAYED.equals(wrongType) ? "MASTERY_DECAY" : "REVIEW_DUE";
            case GradingRules.STEP_DRILL -> "STEP_STUCK";
            case GradingRules.EXPLAIN_KP_THEN_VARIANT ->
                    GradingRules.CONCEPT.equals(wrongType) ? "CONCEPT_GAP" : "WRONG_ANSWER";
            default -> "MASTERY_ADVANCE";
        };
    }

    private Map<String, Object> masteryMap(Long kpId, double pBefore, double pAfter) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("kpId", kpId);
        map.put("pBefore", masteryEngine.scale(pBefore));
        map.put("pAfter", masteryEngine.scale(pAfter));
        map.put("level", masteryEngine.level(pAfter));
        return map;
    }

    private Map<String, Object> askAgentPayload(Long questionId, Long kpId, Long attemptId,
                                                Integer stuckStepNo, BigDecimal stepPassRate, String entryPoint) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("questionId", questionId);
        map.put("kpId", kpId);
        map.put("attemptId", attemptId);
        map.put("stuckStepNo", stuckStepNo);
        map.put("stepPassRate", stepPassRate);
        map.put("entryPoint", entryPoint);
        return map;
    }

    /**
     * 持久化用 snake_case（DDL 注释口径），响应回 camelCase。
     */
    private List<Map<String, Object>> toSnakeCase(List<StepResult> results) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (StepResult result : results) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("seq", result.getSeq());
            map.put("self_rate", result.getSelfRate());
            map.put("key_expr", result.getKeyExpr());
            map.put("verified", result.getVerified());
            list.add(map);
        }
        return list;
    }

    /**
     * 快捷答疑前校验作答归属，返回转发 AI 服务所需的题目与卡点信息（API §3.5.5）。
     */
    public Map<String, Object> attemptForAsk(Long attemptId, Long userId) {
        Attempt attempt = attemptMapper.selectById(attemptId);
        if (attempt == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "作答记录不存在");
        }
        if (!java.util.Objects.equals(attempt.getUserId(), userId)) {
            throw new BizException(ErrorCode.FORBIDDEN_RESOURCE);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("questionId", attempt.getQuestionId());
        data.put("stuckStepNo", attempt.getStuckStepNo());
        return data;
    }

    public List<Map<String, Object>> history(Long userId, Long questionId) {
        List<Attempt> attempts = attemptMapper.selectList(Wrappers.<Attempt>lambdaQuery()
                .eq(Attempt::getUserId, userId)
                .eq(questionId != null, Attempt::getQuestionId, questionId)
                .orderByDesc(Attempt::getId)
                .last("LIMIT 50"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Attempt attempt : attempts) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("attemptId", attempt.getId());
            map.put("questionId", attempt.getQuestionId());
            map.put("correct", attempt.getCorrect());
            map.put("wrongType", attempt.getWrongType());
            map.put("selfRating", attempt.getSelfRating());
            map.put("costMs", attempt.getCostMs());
            map.put("stepPassRate", attempt.getStepPassRate());
            map.put("stuckStepNo", attempt.getStuckStepNo());
            map.put("nextAction", attempt.getNextAction());
            map.put("stepResults", attempt.getStepResults() == null ? null
                    : JsonUtils.parse(attempt.getStepResults(), new TypeReference<List<Map<String, Object>>>() {
            }));
            map.put("createdAt", attempt.getCreatedAt());
            list.add(map);
        }
        return list;
    }

    private String contentHash(AttemptRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append(request.answer() == null ? "" : request.answer()).append('|');
        sb.append(request.selfRating() == null ? "" : request.selfRating()).append('|');
        sb.append(request.stuckStepNo() == null ? "" : request.stuckStepNo()).append('|');
        if (request.stepResults() != null) {
            request.stepResults().stream()
                    .sorted(Comparator.comparing(StepResultRequest::seq))
                    .forEach(s -> sb.append(s.seq()).append(':').append(s.selfRate()).append(':')
                            .append(s.keyExpr() == null ? "" : s.keyExpr()).append(';'));
        }
        return sha256(sb.toString());
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
