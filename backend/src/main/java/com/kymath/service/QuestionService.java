package com.kymath.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.common.PageResult;
import com.kymath.domain.entity.Attempt;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.Paper;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.QuestionKp;
import com.kymath.domain.entity.QuestionMedia;
import com.kymath.domain.entity.WrongBook;
import com.kymath.mapper.AttemptMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.MockExamItemMapper;
import com.kymath.mapper.PaperMapper;
import com.kymath.mapper.QuestionKpMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.QuestionMediaMapper;
import com.kymath.mapper.WrongBookMapper;
import com.kymath.security.SecurityUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 题库与题号墙（API §3.4）。答案与解析的处理遵循：
 *  - question.answer 是唯一标准答案；
 *  - hideAnswer=true 时剔除 answer / analysis（二刷遮答案）。
 */
@Service
public class QuestionService {

    /** 原子考点（题库未逐题打标）用关键词在章节题目里兜底匹配。 */
    private static final Map<String, List<String>> POINT_KEYWORDS = Map.of(
            "导数定义", List.of("导数定义", "导数的定义", "定义求导"),
            "定积分应用", List.of("定积分应用", "定积分的应用"),
            "偏导数与全微分", List.of("偏导数", "全微分")
    );

    private final QuestionMapper questionMapper;
    private final PaperMapper paperMapper;
    private final QuestionMediaMapper mediaMapper;
    private final AttemptMapper attemptMapper;
    private final WrongBookMapper wrongBookMapper;
    private final MockExamItemMapper mockItemMapper;
    private final KnowledgePointMapper kpMapper;
    private final QuestionKpMapper questionKpMapper;

    public QuestionService(QuestionMapper questionMapper, PaperMapper paperMapper,
                           QuestionMediaMapper mediaMapper, AttemptMapper attemptMapper,
                           WrongBookMapper wrongBookMapper, MockExamItemMapper mockItemMapper,
                           KnowledgePointMapper kpMapper, QuestionKpMapper questionKpMapper) {
        this.questionMapper = questionMapper;
        this.paperMapper = paperMapper;
        this.mediaMapper = mediaMapper;
        this.attemptMapper = attemptMapper;
        this.wrongBookMapper = wrongBookMapper;
        this.mockItemMapper = mockItemMapper;
        this.kpMapper = kpMapper;
        this.questionKpMapper = questionKpMapper;
    }

    public PageResult<Map<String, Object>> list(int page, int size, Long kpId, String examType, Integer year,
                                                Integer qType, BigDecimal difficulty, String keyword,
                                                boolean scoreMissing, boolean corrected) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        LambdaQueryWrapper<Question> query = Wrappers.<Question>lambdaQuery()
                .eq(examType != null && !examType.isBlank(), Question::getExamType, examType)
                .eq(year != null, Question::getYear, year)
                .eq(qType != null, Question::getQType, qType)
                .eq(difficulty != null, Question::getDifficulty, difficulty)
                .isNull(scoreMissing, Question::getScore)
                .ge(corrected, Question::getAnswerVersion, 2);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            query.and(w -> w.like(Question::getSourceCode, kw).or().like(Question::getStem, kw));
        }
        if (kpId != null) {
            query.apply("id IN (SELECT question_id FROM question_kp WHERE kp_id = {0})", kpId);
        }
        query.orderByDesc(Question::getYear).orderByAsc(Question::getQNo);
        IPage<Question> result = questionMapper.selectPage(new Page<>(safePage, safeSize), query);
        List<Map<String, Object>> list = result.getRecords().stream().map(this::briefMap).toList();
        return PageResult.of(list, result.getTotal(), safePage, safeSize);
    }

    public Map<String, Object> detail(Long id, boolean hideAnswer) {
        Question question = questionMapper.selectById(id);
        if (question == null) {
            throw new BizException(ErrorCode.QUESTION_NOT_FOUND);
        }
        // 模考进行中（RUNNING）该题属于当前用户的模考场次：强制屏蔽答案与解析
        if (!hideAnswer) {
            try {
                Long userId = SecurityUtils.currentUserId();
                if (userId != null && mockItemMapper.countRunningByQuestion(userId, id) > 0) {
                    hideAnswer = true;
                }
            } catch (Exception ignored) {
                // 未认证场景不做模考屏蔽
            }
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", question.getId());
        map.put("sourceCode", question.getSourceCode());
        map.put("paperId", question.getPaperId());
        map.put("examType", question.getExamType());
        map.put("year", question.getYear());
        map.put("qNo", question.getQNo());
        map.put("qType", question.getQType());
        map.put("score", question.getScore());
        map.put("stem", question.getStem());
        if (!hideAnswer) {
            map.put("answer", question.getAnswer());
            map.put("analysis", parseJson(question.getAnalysis()));
            map.put("steps", steps(question, false));
        } else {
            // 大题分步自评需要步骤骨架；遮答案时只给 seq/action/latex/expectedMs，不下发 keyExpression
            map.put("steps", steps(question, true));
        }
        map.put("tags", parseJson(question.getTags()));
        map.put("kpIds", questionMapper.selectKpIds(id));
        map.put("difficulty", question.getDifficulty());
        map.put("imgUrl", question.getImgUrl());
        map.put("answerVersion", question.getAnswerVersion());
        map.put("correctedAt", question.getCorrectedAt());
        map.put("correctionNote", question.getCorrectionNote());
        map.put("media", media(id));
        return map;
    }

    public List<Map<String, Object>> media(Long questionId) {
        List<QuestionMedia> mediaList = mediaMapper.selectList(Wrappers.<QuestionMedia>lambdaQuery()
                .eq(QuestionMedia::getQuestionId, questionId));
        List<Map<String, Object>> list = new ArrayList<>();
        for (QuestionMedia media : mediaList) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", media.getId());
            map.put("mediaType", media.getMediaType());
            map.put("url", media.getUrl());
            map.put("title", media.getTitle());
            map.put("sourceNote", media.getSourceNote());
            list.add(map);
        }
        return list;
    }

    public List<Map<String, Object>> papers(String examType) {
        List<Paper> papers = paperMapper.selectList(Wrappers.<Paper>lambdaQuery()
                .eq(examType != null && !examType.isBlank(), Paper::getExamType, examType)
                .orderByDesc(Paper::getYear));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Paper paper : papers) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", paper.getId());
            map.put("examType", paper.getExamType());
            map.put("year", paper.getYear());
            map.put("name", paper.getName());
            map.put("qCount", paper.getQCount());
            list.add(map);
        }
        return list;
    }

    /**
     * 题号墙：格子携带「显示题号 / 显示难度 / 我刷的题」三开关所需标记。
     */
    public Map<String, Object> grid(Long paperId, Long userId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "试卷组不存在");
        }
        List<Question> questions = questionMapper.selectList(Wrappers.<Question>lambdaQuery()
                .eq(Question::getPaperId, paperId)
                .orderByAsc(Question::getQNo));

        List<Long> questionIds = questions.stream().map(Question::getId).toList();
        Map<Long, Attempt> latestAttempt = new HashMap<>();
        if (!questionIds.isEmpty()) {
            List<Attempt> attempts = attemptMapper.selectList(Wrappers.<Attempt>lambdaQuery()
                    .eq(Attempt::getUserId, userId)
                    .in(Attempt::getQuestionId, questionIds)
                    .orderByAsc(Attempt::getId));
            for (Attempt attempt : attempts) {
                latestAttempt.put(attempt.getQuestionId(), attempt);
            }
        }
        Map<Long, Boolean> wrongBookMap = new HashMap<>();
        if (!questionIds.isEmpty()) {
            List<WrongBook> wrongBooks = wrongBookMapper.selectList(Wrappers.<WrongBook>lambdaQuery()
                    .eq(WrongBook::getUserId, userId)
                    .in(WrongBook::getQuestionId, questionIds));
            for (WrongBook wrongBook : wrongBooks) {
                wrongBookMap.put(wrongBook.getQuestionId(), wrongBook.getCleared() == null || wrongBook.getCleared() == 0);
            }
        }

        List<Map<String, Object>> cells = new ArrayList<>();
        for (Question question : questions) {
            Attempt attempt = latestAttempt.get(question.getId());
            Map<String, Object> cell = new LinkedHashMap<>();
            cell.put("qNo", question.getQNo());
            cell.put("questionId", question.getId());
            cell.put("qType", question.getQType());
            cell.put("difficulty", question.getDifficulty());
            cell.put("attempted", attempt != null);
            cell.put("correct", attempt == null || attempt.getCorrect() == null ? null : attempt.getCorrect() == 1);
            cell.put("inWrongBook", Boolean.TRUE.equals(wrongBookMap.get(question.getId())));
            cells.add(cell);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("paperId", paper.getId());
        result.put("name", paper.getName());
        result.put("examType", paper.getExamType());
        result.put("year", paper.getYear());
        result.put("qCount", paper.getQCount() == null ? cells.size() : paper.getQCount());
        result.put("cells", cells);
        return result;
    }

    /**
     * 章节 / 知识点专项练习墙：按章节（含子考点）与可选知识点、年份筛题，并带上作答状态。
     */
    public Map<String, Object> chapterGrid(Long userId, String examType, Long chapterId, Long pointId, Integer year) {
        KnowledgePoint chapter = kpMapper.selectById(chapterId);
        if (chapter == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "章节不存在");
        }
        String pointName = null;
        String pointKeywords = null;
        if (pointId != null) {
            KnowledgePoint point = kpMapper.selectById(pointId);
            if (point != null) {
                pointName = point.getName();
                pointKeywords = point.getMatchKeywords();
            }
        }
        List<KnowledgePoint> subtree = kpMapper.selectList(Wrappers.<KnowledgePoint>lambdaQuery()
                .eq(KnowledgePoint::getPath, chapter.getPath())
                .or()
                .likeRight(KnowledgePoint::getPath, chapter.getPath() + "/"));
        List<Long> kpIds = subtree.stream().map(KnowledgePoint::getId).toList();
        List<Long> questionIds = new ArrayList<>();
        if (!kpIds.isEmpty()) {
            List<QuestionKp> links = questionKpMapper.selectList(Wrappers.<QuestionKp>lambdaQuery()
                    .in(QuestionKp::getKpId, kpIds));
            links.stream().map(QuestionKp::getQuestionId).distinct().forEach(questionIds::add);
        }

        List<Question> questions = new ArrayList<>();
        if (!questionIds.isEmpty()) {
            LambdaQueryWrapper<Question> query = Wrappers.<Question>lambdaQuery()
                    .in(Question::getId, questionIds)
                    .eq(examType != null && !examType.isBlank(), Question::getExamType, examType)
                    .eq(year != null, Question::getYear, year);
            if (pointName != null && !pointName.isBlank()) {
                List<String> keywords;
                if (pointKeywords != null && !pointKeywords.isBlank()) {
                    keywords = Arrays.stream(pointKeywords.split("[,，;；]"))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .distinct()
                            .toList();
                } else {
                    keywords = POINT_KEYWORDS.getOrDefault(pointName, List.of(pointName));
                }
                if (keywords.isEmpty()) {
                    keywords = List.of(pointName);
                }
                List<String> matchKeywords = keywords;
                query.and(w -> {
                    for (int i = 0; i < matchKeywords.size(); i++) {
                        String kw = matchKeywords.get(i);
                        if (i > 0) {
                            w.or();
                        }
                        w.like(Question::getStem, kw).or().like(Question::getAnalysis, kw);
                    }
                });
            }
            query.orderByDesc(Question::getYear).orderByAsc(Question::getQNo);
            questions = questionMapper.selectList(query);
        }

        List<Long> ids = questions.stream().map(Question::getId).toList();
        Map<Long, Attempt> latestAttempt = new HashMap<>();
        if (!ids.isEmpty()) {
            List<Attempt> attempts = attemptMapper.selectList(Wrappers.<Attempt>lambdaQuery()
                    .eq(Attempt::getUserId, userId)
                    .in(Attempt::getQuestionId, ids)
                    .orderByAsc(Attempt::getId));
            for (Attempt attempt : attempts) {
                latestAttempt.put(attempt.getQuestionId(), attempt);
            }
        }
        Map<Long, Boolean> wrongBookMap = new HashMap<>();
        if (!ids.isEmpty()) {
            List<WrongBook> wrongBooks = wrongBookMapper.selectList(Wrappers.<WrongBook>lambdaQuery()
                    .eq(WrongBook::getUserId, userId)
                    .in(WrongBook::getQuestionId, ids));
            for (WrongBook wrongBook : wrongBooks) {
                wrongBookMap.put(wrongBook.getQuestionId(), wrongBook.getCleared() == null || wrongBook.getCleared() == 0);
            }
        }

        List<Map<String, Object>> cells = new ArrayList<>();
        int done = 0;
        for (Question question : questions) {
            Attempt attempt = latestAttempt.get(question.getId());
            if (attempt != null) {
                done++;
            }
            Map<String, Object> cell = new LinkedHashMap<>();
            cell.put("questionId", question.getId());
            cell.put("qNo", question.getQNo());
            cell.put("year", question.getYear());
            cell.put("examType", question.getExamType());
            cell.put("qType", question.getQType());
            cell.put("difficulty", question.getDifficulty());
            cell.put("attempted", attempt != null);
            cell.put("correct", attempt == null || attempt.getCorrect() == null ? null : attempt.getCorrect() == 1);
            cell.put("inWrongBook", Boolean.TRUE.equals(wrongBookMap.get(question.getId())));
            cells.add(cell);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("chapterId", chapter.getId());
        result.put("chapterName", chapter.getName());
        result.put("pointId", pointId);
        result.put("pointName", pointName);
        result.put("examType", examType);
        result.put("year", year);
        result.put("total", cells.size());
        result.put("done", done);
        result.put("cells", cells);
        return result;
    }

    private Map<String, Object> briefMap(Question question) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", question.getId());
        map.put("sourceCode", question.getSourceCode());
        map.put("examType", question.getExamType());
        map.put("year", question.getYear());
        map.put("qNo", question.getQNo());
        map.put("qType", question.getQType());
        map.put("score", question.getScore());
        map.put("difficulty", question.getDifficulty());
        map.put("stem", question.getStem());
        map.put("answerVersion", question.getAnswerVersion());
        map.put("batchId", question.getBatchId());
        map.put("kpIds", questionMapper.selectKpIds(question.getId()));
        return map;
    }

    private Object parseJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        return JsonUtils.parse(json, new TypeReference<Map<String, Object>>() {
        });
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> steps(Question question, boolean maskKeyExpression) {
        List<Map<String, Object>> result = new ArrayList<>();
        Object analysis = parseJson(question.getAnalysis());
        if (!(analysis instanceof Map<?, ?> analysisMap)) {
            return result;
        }
        Object rawSteps = analysisMap.get("steps");
        if (!(rawSteps instanceof List<?> stepList)) {
            return result;
        }
        for (Object item : stepList) {
            if (!(item instanceof Map<?, ?> step)) {
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) step);
            if (maskKeyExpression) {
                copy.remove("keyExpression");
                copy.remove("rationale");
            }
            result.add(copy);
        }
        return result;
    }
}
