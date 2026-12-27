package com.kymath.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.common.LatexUtils;
import com.kymath.common.PageResult;
import com.kymath.domain.entity.MockExam;
import com.kymath.domain.entity.MockExamItem;
import com.kymath.domain.entity.Paper;
import com.kymath.domain.entity.Question;
import com.kymath.dto.mock.MockAnswerRequest;
import com.kymath.mapper.MockExamItemMapper;
import com.kymath.mapper.MockExamMapper;
import com.kymath.mapper.PaperMapper;
import com.kymath.mapper.QuestionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 整卷限时模考（API §3.12）：服务端计时、逐题暂存、交卷幂等。
 * 模考只写 mock_exam / mock_exam_item，不写 attempt、不更新 mastery、不进入错题本与复习排期。
 */
@Service
public class MockService {

    private static final String RUNNING = "RUNNING";
    private static final String SUBMITTED = "SUBMITTED";
    private static final String EXPIRED = "EXPIRED";
    private static final int DEFAULT_DURATION_SEC = 10800;

    private final MockExamMapper examMapper;
    private final MockExamItemMapper itemMapper;
    private final PaperMapper paperMapper;
    private final QuestionMapper questionMapper;

    public MockService(MockExamMapper examMapper, MockExamItemMapper itemMapper,
                       PaperMapper paperMapper, QuestionMapper questionMapper) {
        this.examMapper = examMapper;
        this.itemMapper = itemMapper;
        this.paperMapper = paperMapper;
        this.questionMapper = questionMapper;
    }

    @Transactional
    public Map<String, Object> start(Long userId, Long paperId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "试卷组不存在");
        }
        MockExam running = examMapper.selectOne(Wrappers.<MockExam>lambdaQuery()
                .eq(MockExam::getUserId, userId)
                .eq(MockExam::getPaperId, paperId)
                .eq(MockExam::getStatus, RUNNING)
                .last("LIMIT 1"));
        if (running != null) {
            throw new BizException(ErrorCode.MOCK_STATE_INVALID, "该卷已有进行中的模考，请恢复现场");
        }
        List<Question> questions = questionsOf(paperId);
        if (questions.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "该卷暂无题目，请先在管理后台导入题源");
        }
        MockExam exam = new MockExam();
        exam.setUserId(userId);
        exam.setPaperId(paperId);
        exam.setExamType(paper.getExamType());
        exam.setStartedAt(LocalDateTime.now());
        exam.setDurationSec(DEFAULT_DURATION_SEC);
        exam.setStatus(RUNNING);
        examMapper.insert(exam);
        for (Question question : questions) {
            MockExamItem item = new MockExamItem();
            item.setMockId(exam.getId());
            item.setQuestionId(question.getId());
            item.setQNo(question.getQNo());
            itemMapper.insert(item);
        }
        return runningScene(exam, paper, questions, List.of());
    }

    @Transactional
    public Map<String, Object> resume(Long userId, Long mockId) {
        MockExam exam = owned(userId, mockId);
        Paper paper = paperMapper.selectById(exam.getPaperId());
        List<Question> questions = questionsOf(exam.getPaperId());
        List<MockExamItem> items = itemsOf(mockId);
        if (RUNNING.equals(exam.getStatus()) && isOverdue(exam)) {
            exam.setStatus(EXPIRED);
            examMapper.updateById(exam);
        }
        if (SUBMITTED.equals(exam.getStatus()) || EXPIRED.equals(exam.getStatus())) {
            return report(exam, paper, questions, items);
        }
        return runningScene(exam, paper, questions, items);
    }

    @Transactional
    public Map<String, Object> saveAnswer(Long userId, Long mockId, MockAnswerRequest req) {
        MockExam exam = owned(userId, mockId);
        if (!RUNNING.equals(exam.getStatus())) {
            throw new BizException(ErrorCode.MOCK_STATE_INVALID, "模考已结束，不能继续作答");
        }
        if (isOverdue(exam)) {
            exam.setStatus(EXPIRED);
            examMapper.updateById(exam);
            throw new BizException(ErrorCode.MOCK_TIMEOUT);
        }
        MockExamItem item = itemMapper.selectOne(Wrappers.<MockExamItem>lambdaQuery()
                .eq(MockExamItem::getMockId, mockId)
                .eq(MockExamItem::getQuestionId, req.questionId())
                .last("LIMIT 1"));
        if (item == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "题目不在本场模考中");
        }
        Question question = questionMapper.selectById(req.questionId());
        if (question == null) {
            throw new BizException(ErrorCode.QUESTION_NOT_FOUND);
        }
        item.setAnswerSnapshot(req.answerSnapshot());
        item.setStepResults(req.stepResults() == null ? null : JsonUtils.toJson(req.stepResults()));
        item.setSelfRating(req.selfRating());
        item.setCostMs(req.costMs());
        if (isObjective(question)) {
            String snapshot = req.answerSnapshot();
            item.setCorrect(snapshot == null || snapshot.isBlank() ? null
                    : (objectiveCorrect(question, snapshot) ? 1 : 0));
        } else {
            item.setCorrect(null);
        }
        itemMapper.updateById(item);

        long answered = itemMapper.selectCount(Wrappers.<MockExamItem>lambdaQuery()
                .eq(MockExamItem::getMockId, mockId)
                .and(w -> w.isNotNull(MockExamItem::getAnswerSnapshot).ne(MockExamItem::getAnswerSnapshot, "")
                        .or().isNotNull(MockExamItem::getStepResults)));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("saved", true);
        result.put("answered", answered);
        return result;
    }

    @Transactional
    public Map<String, Object> submit(Long userId, Long mockId) {
        MockExam exam = owned(userId, mockId);
        if (SUBMITTED.equals(exam.getStatus())) {
            return submitResult(exam);
        }
        if (EXPIRED.equals(exam.getStatus())) {
            throw new BizException(ErrorCode.MOCK_TIMEOUT);
        }
        if (!RUNNING.equals(exam.getStatus())) {
            throw new BizException(ErrorCode.MOCK_STATE_INVALID);
        }
        if (isOverdue(exam)) {
            exam.setStatus(EXPIRED);
            examMapper.updateById(exam);
            throw new BizException(ErrorCode.MOCK_TIMEOUT);
        }

        List<MockExamItem> items = itemsOf(mockId);
        List<Question> questions = questionsOf(exam.getPaperId());
        Map<Long, Question> questionMap = new HashMap<>();
        for (Question question : questions) {
            questionMap.put(question.getId(), question);
        }

        BigDecimal objectiveScore = BigDecimal.ZERO;
        double subjectiveRateSum = 0;
        int subjectiveCount = 0;
        List<Map<String, Object>> timeDist = new ArrayList<>();
        for (MockExamItem item : items) {
            Question question = questionMap.get(item.getQuestionId());
            if (question == null) {
                continue;
            }
            Map<String, Object> td = new LinkedHashMap<>();
            td.put("qNo", question.getQNo());
            td.put("costMs", item.getCostMs() == null ? 0 : item.getCostMs());
            timeDist.add(td);
            if (isObjective(question)) {
                if (item.getCorrect() == null && item.getAnswerSnapshot() != null && !item.getAnswerSnapshot().isBlank()) {
                    item.setCorrect(objectiveCorrect(question, item.getAnswerSnapshot()) ? 1 : 0);
                    itemMapper.updateById(item);
                }
                if (item.getCorrect() != null && item.getCorrect() == 1) {
                    objectiveScore = objectiveScore.add(scoreOf(question));
                }
            } else {
                item.setCorrect(null);
                subjectiveRateSum += stepRate(question, item.getStepResults());
                subjectiveCount++;
            }
        }
        BigDecimal subjectiveRate = subjectiveCount == 0 ? null
                : BigDecimal.valueOf(subjectiveRateSum / subjectiveCount).setScale(3, RoundingMode.HALF_UP);
        exam.setStatus(SUBMITTED);
        exam.setSubmittedAt(LocalDateTime.now());
        exam.setObjectiveScore(objectiveScore.setScale(2, RoundingMode.HALF_UP));
        exam.setSubjectiveRate(subjectiveRate);
        exam.setTimeDist(JsonUtils.toJson(timeDist));
        examMapper.updateById(exam);
        return submitResult(exam);
    }

    public PageResult<Map<String, Object>> history(Long userId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 50);
        IPage<MockExam> result = examMapper.selectPage(new Page<>(safePage, safeSize),
                Wrappers.<MockExam>lambdaQuery()
                        .eq(MockExam::getUserId, userId)
                        .orderByDesc(MockExam::getStartedAt));
        List<Map<String, Object>> list = new ArrayList<>();
        for (MockExam exam : result.getRecords()) {
            Paper paper = paperMapper.selectById(exam.getPaperId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("mockId", exam.getId());
            row.put("paperId", exam.getPaperId());
            row.put("year", paper == null ? null : paper.getYear());
            row.put("examType", exam.getExamType());
            row.put("status", exam.getStatus());
            row.put("startedAt", exam.getStartedAt());
            row.put("submittedAt", exam.getSubmittedAt());
            row.put("objectiveScore", exam.getObjectiveScore());
            row.put("subjectiveRate", exam.getSubjectiveRate());
            row.put("durationSec", exam.getDurationSec());
            row.put("usedSec", usedSec(exam));
            row.put("remainingSec", remainingSec(exam));
            list.add(row);
        }
        return PageResult.of(list, result.getTotal(), safePage, safeSize);
    }

    // ---------- 内部方法 ----------

    private MockExam owned(Long userId, Long mockId) {
        MockExam exam = examMapper.selectById(mockId);
        if (exam == null || !exam.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.MOCK_NOT_FOUND);
        }
        return exam;
    }

    private List<Question> questionsOf(Long paperId) {
        return questionMapper.selectList(Wrappers.<Question>lambdaQuery()
                .eq(Question::getPaperId, paperId)
                .orderByAsc(Question::getQNo));
    }

    private List<MockExamItem> itemsOf(Long mockId) {
        return itemMapper.selectList(Wrappers.<MockExamItem>lambdaQuery()
                .eq(MockExamItem::getMockId, mockId)
                .orderByAsc(MockExamItem::getQNo));
    }

    private boolean isObjective(Question question) {
        return question.getQType() != null && question.getQType() != 3;
    }

    private boolean objectiveCorrect(Question question, String answer) {
        return LatexUtils.normalizeAnswer(answer).equalsIgnoreCase(LatexUtils.normalizeAnswer(question.getAnswer()));
    }

    private BigDecimal scoreOf(Question question) {
        if (question.getScore() != null) {
            return question.getScore();
        }
        return isObjective(question) ? BigDecimal.valueOf(5) : BigDecimal.TEN;
    }

    private LocalDateTime deadline(MockExam exam) {
        int duration = exam.getDurationSec() == null ? DEFAULT_DURATION_SEC : exam.getDurationSec();
        return exam.getStartedAt().plusSeconds(duration);
    }

    private boolean isOverdue(MockExam exam) {
        return LocalDateTime.now().isAfter(deadline(exam));
    }

    private long remainingSec(MockExam exam) {
        if (!RUNNING.equals(exam.getStatus())) {
            return 0;
        }
        long seconds = Duration.between(LocalDateTime.now(), deadline(exam)).getSeconds();
        return Math.max(0, seconds);
    }

    private long usedSec(MockExam exam) {
        LocalDateTime end = exam.getSubmittedAt() == null ? LocalDateTime.now() : exam.getSubmittedAt();
        return Math.max(0, Duration.between(exam.getStartedAt(), end).getSeconds());
    }

    private Map<String, Object> paperMap(Paper paper) {
        if (paper == null) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", paper.getId());
        map.put("year", paper.getYear());
        map.put("examType", paper.getExamType());
        map.put("name", paper.getName());
        map.put("qCount", paper.getQCount());
        return map;
    }

    private Map<String, Object> submitResult(MockExam exam) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mockId", exam.getId());
        result.put("status", exam.getStatus());
        result.put("objectiveScore", exam.getObjectiveScore());
        result.put("subjectiveRate", exam.getSubjectiveRate());
        result.put("durationSec", exam.getDurationSec());
        result.put("usedSec", usedSec(exam));
        result.put("timeDist", parseList(exam.getTimeDist()));
        result.put("bySubject", List.of());
        return result;
    }

    private Map<String, Object> runningScene(MockExam exam, Paper paper, List<Question> questions, List<MockExamItem> items) {
        Map<Long, MockExamItem> itemMap = new HashMap<>();
        for (MockExamItem item : items) {
            itemMap.put(item.getQuestionId(), item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mockId", exam.getId());
        result.put("status", exam.getStatus());
        result.put("startedAt", exam.getStartedAt());
        result.put("durationSec", exam.getDurationSec());
        result.put("deadlineAt", deadline(exam));
        result.put("remainingSec", remainingSec(exam));
        result.put("paper", paperMap(paper));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Question question : questions) {
            MockExamItem item = itemMap.get(question.getId());
            Map<String, Object> row = questionRow(question, false);
            row.put("answerSnapshot", item == null ? null : item.getAnswerSnapshot());
            row.put("stepResults", item == null ? null : parseList(item.getStepResults()));
            row.put("selfRating", item == null ? null : item.getSelfRating());
            row.put("costMs", item == null ? null : item.getCostMs());
            list.add(row);
        }
        result.put("questions", list);
        return result;
    }

    private Map<String, Object> report(MockExam exam, Paper paper, List<Question> questions, List<MockExamItem> items) {
        Map<Long, MockExamItem> itemMap = new HashMap<>();
        for (MockExamItem item : items) {
            itemMap.put(item.getQuestionId(), item);
        }
        BigDecimal choiceScore = BigDecimal.ZERO;
        BigDecimal choiceTotal = BigDecimal.ZERO;
        BigDecimal blankScore = BigDecimal.ZERO;
        BigDecimal blankTotal = BigDecimal.ZERO;
        BigDecimal subjectiveTotal = BigDecimal.ZERO;
        List<Integer> choiceWrong = new ArrayList<>();
        List<Integer> blankWrong = new ArrayList<>();
        List<Integer> lowSubjective = new ArrayList<>();
        int unanswered = 0;
        int subjectiveCount = 0;

        List<Map<String, Object>> list = new ArrayList<>();
        for (Question question : questions) {
            MockExamItem item = itemMap.get(question.getId());
            Map<String, Object> row = questionRow(question, true);
            row.put("answerSnapshot", item == null ? null : item.getAnswerSnapshot());
            row.put("stepResults", item == null ? null : parseList(item.getStepResults()));
            row.put("selfRating", item == null ? null : item.getSelfRating());
            row.put("costMs", item == null || item.getCostMs() == null ? 0 : item.getCostMs());
            row.put("correct", item == null || isObjective(question) ? (item == null ? null : item.getCorrect()) : null);
            BigDecimal score = scoreOf(question);
            if (isObjective(question)) {
                boolean answered = item != null && item.getAnswerSnapshot() != null && !item.getAnswerSnapshot().isBlank();
                if (!answered) {
                    unanswered++;
                }
                if (question.getQType() != null && question.getQType() == 1) {
                    choiceTotal = choiceTotal.add(score);
                    if (item != null && item.getCorrect() != null && item.getCorrect() == 1) {
                        choiceScore = choiceScore.add(score);
                    } else if (answered) {
                        choiceWrong.add(question.getQNo());
                    }
                } else {
                    blankTotal = blankTotal.add(score);
                    if (item != null && item.getCorrect() != null && item.getCorrect() == 1) {
                        blankScore = blankScore.add(score);
                    } else if (answered) {
                        blankWrong.add(question.getQNo());
                    }
                }
            } else {
                subjectiveTotal = subjectiveTotal.add(score);
                subjectiveCount++;
                double rate = stepRate(question, item == null ? null : item.getStepResults());
                boolean answered = item != null && item.getStepResults() != null && !item.getStepResults().isBlank()
                        && !"[]".equals(item.getStepResults());
                if (!answered) {
                    unanswered++;
                }
                if (rate < 0.8) {
                    lowSubjective.add(question.getQNo());
                }
            }
            list.add(row);
        }

        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("score", choiceScore);
        choice.put("total", choiceTotal);
        choice.put("wrongQNos", choiceWrong);
        Map<String, Object> blank = new LinkedHashMap<>();
        blank.put("score", blankScore);
        blank.put("total", blankTotal);
        blank.put("wrongQNos", blankWrong);
        Map<String, Object> subjective = new LinkedHashMap<>();
        subjective.put("rate", exam.getSubjectiveRate());
        subjective.put("total", subjectiveTotal);
        subjective.put("count", subjectiveCount);
        subjective.put("lowQNos", lowSubjective);
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("choice", choice);
        stats.put("blank", blank);
        stats.put("subjective", subjective);
        stats.put("unanswered", unanswered);
        stats.put("objectiveFull", choiceTotal.add(blankTotal));
        stats.put("subjectiveFull", subjectiveTotal);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mockId", exam.getId());
        result.put("status", exam.getStatus());
        result.put("startedAt", exam.getStartedAt());
        result.put("submittedAt", exam.getSubmittedAt());
        result.put("objectiveScore", exam.getObjectiveScore());
        result.put("subjectiveRate", exam.getSubjectiveRate());
        result.put("durationSec", exam.getDurationSec());
        result.put("usedSec", usedSec(exam));
        result.put("timeDist", parseList(exam.getTimeDist()));
        result.put("paper", paperMap(paper));
        result.put("stats", stats);
        result.put("questions", list);
        return result;
    }

    private Map<String, Object> questionRow(Question question, boolean reveal) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("questionId", question.getId());
        row.put("qNo", question.getQNo());
        row.put("qType", question.getQType());
        row.put("score", scoreOf(question));
        row.put("scoreEstimated", question.getScore() == null);
        row.put("difficulty", question.getDifficulty());
        row.put("stem", question.getStem());
        Map<String, Object> tags = parseMap(question.getTags());
        if (reveal) {
            row.put("tags", tags);
            row.put("answer", question.getAnswer());
            row.put("analysis", parseMap(question.getAnalysis()));
        } else {
            Map<String, Object> safeTags = new LinkedHashMap<>();
            if (tags != null && tags.get("options") instanceof Map<?, ?> options && !options.isEmpty()) {
                safeTags.put("options", options);
            }
            row.put("tags", safeTags);
        }
        List<Map<String, Object>> stepList = new ArrayList<>();
        for (Map<String, Object> step : steps(question)) {
            Map<String, Object> copy = new LinkedHashMap<>(step);
            if (!reveal) {
                copy.remove("keyExpression");
                copy.remove("rationale");
            }
            stepList.add(copy);
        }
        row.put("steps", stepList);
        return row;
    }

    private double stepRate(Question question, String stepResultsJson) {
        List<Map<String, Object>> stepList = steps(question);
        int total = stepList.size();
        if (total == 0) {
            return 0;
        }
        List<Map<String, Object>> parsed = parseList(stepResultsJson);
        if (parsed == null || parsed.isEmpty()) {
            return 0;
        }
        int ok = 0;
        for (Map<String, Object> item : parsed) {
            if ("OK".equals(String.valueOf(item.get("selfRate")))) {
                ok++;
            }
        }
        return Math.min(1.0, ok / (double) total);
    }

    private List<Map<String, Object>> steps(Question question) {
        Map<String, Object> analysis = parseMap(question.getAnalysis());
        if (analysis == null || !(analysis.get("steps") instanceof List<?> rawSteps)) {
            return List.of();
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (Object item : rawSteps) {
            if (item instanceof Map<?, ?> step) {
                Map<String, Object> copy = new LinkedHashMap<>();
                step.forEach((key, value) -> copy.put(String.valueOf(key), value));
                list.add(copy);
            }
        }
        return list;
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        return JsonUtils.parse(json, new TypeReference<Map<String, Object>>() {
        });
    }

    private List<Map<String, Object>> parseList(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        return JsonUtils.parse(json, new TypeReference<List<Map<String, Object>>>() {
        });
    }
}
