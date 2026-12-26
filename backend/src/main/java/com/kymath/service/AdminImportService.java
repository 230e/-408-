package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.domain.entity.ImportBatch;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.Paper;
import com.kymath.domain.entity.Question;
import com.kymath.mapper.ImportBatchMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.PaperMapper;
import com.kymath.mapper.QuestionKpMapper;
import com.kymath.mapper.QuestionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 题源源格式导入（唯一录入输入 数学X_YYYY.json），契约见 API §3.10 与系统设计 §4.3.9。
 *
 * 边界：
 *  - 只做结构映射与清洗，不改写题干、不生成答案；
 *  - 硬阻塞项缺失 → 3007，整批不落库；
 *  - kpPaths 不允许臆造，缺字段就是 3007；
 *  - 越纲考点 → 3002。
 */
@Service
public class AdminImportService {

    private static final Map<String, String> PAPER_TO_EXAM = Map.of(
            "数学一", "NUM1", "数学二", "NUM2", "数学三", "NUM3");
    private static final Map<String, Integer> TYPE_TO_QTYPE = Map.of(
            "选择", 1, "填空", 2, "解答", 3, "证明", 3);
    private static final List<String> UNSUPPORTED_LATEX = List.of(
            "\\includegraphics", "\\documentclass", "\\usepackage", "\\begin{document}");

    private final QuestionMapper questionMapper;
    private final QuestionKpMapper questionKpMapper;
    private final KnowledgePointMapper kpMapper;
    private final PaperMapper paperMapper;
    private final ImportBatchMapper batchMapper;
    private final TransactionTemplate transactionTemplate;

    public AdminImportService(QuestionMapper questionMapper, QuestionKpMapper questionKpMapper,
                              KnowledgePointMapper kpMapper, PaperMapper paperMapper,
                              ImportBatchMapper batchMapper, TransactionTemplate transactionTemplate) {
        this.questionMapper = questionMapper;
        this.questionKpMapper = questionKpMapper;
        this.kpMapper = kpMapper;
        this.paperMapper = paperMapper;
        this.batchMapper = batchMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 校验失败时必须以 3007 返回，且 import_batch 要留痕；
     * 因此本方法不加 @Transactional，只把成功落库的一段包进 TransactionTemplate，
     * 否则 throw BizException 会把「失败批次留痕」一起回滚掉。
     */
    public Map<String, Object> importSource(String fileName, JsonNode root, Long operatorId) {
        String paperName = text(root, "paper");
        String examType = PAPER_TO_EXAM.get(paperName);
        if (examType == null) {
            throw reject(fileName, operatorId, 0,
                    List.of("paper（中文科类无法映射，仅支持 数学一/二/三）"), List.of(), List.of(), null);
        }
        Integer year = root.hasNonNull("year") ? root.get("year").asInt() : null;
        JsonNode questionsNode = root.get("questions");
        if (year == null || questionsNode == null || !questionsNode.isArray() || questionsNode.isEmpty()) {
            throw reject(fileName, operatorId, 0,
                    List.of("year / questions[]"), List.of(), List.of(), null);
        }
        int count = root.hasNonNull("count") ? root.get("count").asInt() : -1;
        if (count != questionsNode.size()) {
            throw reject(fileName, operatorId, questionsNode.size(),
                    List.of("count 与 questions.length 不一致"), List.of(), List.of(), null);
        }

        Set<Integer> indexes = new LinkedHashSet<>();
        List<String> hardGlobal = new ArrayList<>();
        List<String> softGlobal = new ArrayList<>();
        List<Map<String, Object>> byQuestion = new ArrayList<>();
        List<Question> toInsert = new ArrayList<>();
        List<List<Long>> kpIdsPerQuestion = new ArrayList<>();

        for (JsonNode node : questionsNode) {
            int index = node.path("index").asInt();
            String type = text(node, "type");
            Integer qType = TYPE_TO_QTYPE.get(type);
            List<String> missing = new ArrayList<>();

            if (index <= 0 || !indexes.add(index)) {
                hardGlobal.add("index 必须为正且不重复");
                continue;
            }
            if (qType == null) {
                missing.add("type（选择/填空/解答/证明）");
            }
            if (text(node, "stem").isBlank() || text(node, "answer").isBlank()) {
                missing.add("stem / answer");
            }
            if (text(node, "analysis").isBlank()) {
                missing.add("analysis");
            }
            if (text(node, "analysisSource").isBlank()) {
                missing.add("analysis.source（版权确认）");
            }
            List<String> kpPaths = stringList(node.get("kpPaths"));
            if (kpPaths.isEmpty()) {
                missing.add("kpPaths");
            }
            JsonNode steps = node.get("analysisSteps");
            if (qType != null && qType == 3) {
                if (steps == null || !steps.isArray() || steps.isEmpty()) {
                    missing.add("analysis.steps[]");
                } else {
                    for (JsonNode step : steps) {
                        if (text(step, "keyExpression").isBlank()) {
                            missing.add("analysis.steps[].keyExpression");
                            break;
                        }
                    }
                }
            }
            if (node.hasNonNull("score")) {
                // 软阻塞：允许缺省
            } else {
                softGlobal.add("score");
            }
            if (node.hasNonNull("difficulty") && node.get("difficulty").asDouble() == 0) {
                softGlobal.add("difficulty（源值 0 已置空）");
            }

            String code = sourceCode(examType, year, index);
            Long duplicated = questionMapper.selectCount(Wrappers.<Question>lambdaQuery()
                    .eq(Question::getSourceCode, code));
            if (duplicated != null && duplicated > 0) {
                throw new BizException(ErrorCode.SOURCE_CODE_DUPLICATED, "sourceCode 重复：" + code);
            }

            if (!missing.isEmpty()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("sourceCode", code);
                item.put("missing", missing);
                byQuestion.add(item);
                continue;
            }

            List<Long> kpIds = resolveKpIds(kpPaths, examType, code);
            kpIdsPerQuestion.add(kpIds);

            Question question = new Question();
            question.setSourceCode(code);
            question.setExamType(examType);
            question.setYear(year);
            question.setQNo(index);
            question.setQType(qType);
            question.setScore(node.hasNonNull("score") ? BigDecimal.valueOf(node.get("score").asDouble()) : null);
            question.setStem(cleanStem(text(node, "stem")));
            question.setAnswer(qType == 3 ? text(node, "answer") : stripDollar(text(node, "answer")));
            question.setAnalysis(buildAnalysis(node, qType, steps));
            question.setTags(buildTags(node, year));
            question.setDifficulty(node.hasNonNull("difficulty") && node.get("difficulty").asDouble() != 0
                    ? BigDecimal.valueOf(node.get("difficulty").asDouble()) : null);
            toInsert.add(question);
        }

        if (!hardGlobal.isEmpty() || !byQuestion.isEmpty()) {
            throw reject(fileName, operatorId, questionsNode.size(), hardGlobal, softGlobal, byQuestion,
                    eraWarning(year));
        }

        return transactionTemplate.execute(status -> persist(fileName, operatorId, examType, paperName,
                year, questionsNode.size(), toInsert, kpIdsPerQuestion, softGlobal));
    }

    private Map<String, Object> persist(String fileName, Long operatorId, String examType, String paperName,
                                        int year, int total, List<Question> toInsert,
                                        List<List<Long>> kpIdsPerQuestion, List<String> softGlobal) {
        ImportBatch batch = new ImportBatch();
        batch.setFileName(fileName);
        batch.setOperatorId(operatorId);
        batch.setTotal(total);
        batch.setSuccess(0);
        batch.setFailed(0);
        batch.setStatus("RUNNING");
        batchMapper.insert(batch);

        Paper paper = paperMapper.selectOne(Wrappers.<Paper>lambdaQuery()
                .eq(Paper::getExamType, examType)
                .eq(Paper::getYear, year));
        if (paper == null) {
            paper = new Paper();
            paper.setExamType(examType);
            paper.setYear(year);
            paper.setName(year + " " + paperName + " 真题");
            paper.setQCount(total);
            paperMapper.insert(paper);
        }

        for (int i = 0; i < toInsert.size(); i++) {
            Question question = toInsert.get(i);
            question.setPaperId(paper.getId());
            question.setBatchId(batch.getId());
            question.setAnswerVersion(1);
            questionMapper.insert(question);
            for (Long kpId : kpIdsPerQuestion.get(i)) {
                questionKpMapper.upsert(question.getId(), kpId, BigDecimal.ONE);
            }
        }

        batch.setSuccess(toInsert.size());
        batch.setFailed(total - toInsert.size());
        batch.setStatus("SUCCESS");
        batch.setErrorLog(softGlobal.isEmpty() ? null
                : JsonUtils.toJson(Map.of("soft", softGlobal, "eraWarning", eraWarning(year))));
        batchMapper.updateById(batch);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchId", batch.getId());
        result.put("paperId", paper.getId());
        result.put("accepted", toInsert.size());
        result.put("rejected", total - toInsert.size());
        result.put("softWarnings", softGlobal);
        result.put("eraWarning", eraWarning(year));
        return result;
    }

    /**
     * 人工维护 analysis.steps 与 keyExpression（v1.2 校验基准）。
     */
    @Transactional
    public Map<String, Object> updateSteps(Long questionId, JsonNode body) {
        Question question = questionMapper.selectById(questionId);
        if (question == null) {
            throw new BizException(ErrorCode.QUESTION_NOT_FOUND);
        }
        JsonNode steps = body.get("steps");
        if (steps == null || !steps.isArray()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "steps 必须为数组");
        }
        List<Map<String, Object>> parsed = new ArrayList<>();
        for (JsonNode step : steps) {
            int seq = step.path("seq").asInt();
            String keyExpression = text(step, "keyExpression");
            if (seq <= 0 || keyExpression.isBlank()) {
                throw new BizException(ErrorCode.PARAM_INVALID, "seq 与 keyExpression 必填（人工预标）");
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("seq", seq);
            item.put("action", text(step, "action"));
            item.put("rationale", text(step, "rationale"));
            item.put("latex", text(step, "latex"));
            item.put("keyExpression", keyExpression);
            item.put("expectedMs", step.hasNonNull("expectedMs") ? step.get("expectedMs").asInt() : null);
            parsed.add(item);
        }
        Map<String, Object> analysis = question.getAnalysis() == null ? new LinkedHashMap<>()
                : JsonUtils.parse(question.getAnalysis(), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
        });
        analysis.put("steps", parsed);
        if (body.hasNonNull("source")) {
            analysis.put("source", body.get("source").asText());
        }
        question.setAnalysis(JsonUtils.toJson(analysis));
        questionMapper.updateById(question);
        return Map.of("questionId", questionId, "stepCount", parsed.size());
    }

    private List<Long> resolveKpIds(List<String> kpPaths, String examType, String sourceCode) {
        int mask = PlanService.examMask(examType);
        List<Long> ids = new ArrayList<>();
        for (String path : kpPaths) {
            KnowledgePoint kp = kpMapper.selectOne(Wrappers.<KnowledgePoint>lambdaQuery()
                    .eq(KnowledgePoint::getPath, path));
            if (kp == null) {
                throw new BizException(ErrorCode.IMPORT_INVALID, "考点路径不存在：" + path + "（" + sourceCode + "）");
            }
            if ((kp.getApplicableExams() & mask) == 0) {
                throw new BizException(ErrorCode.KP_NOT_IN_EXAM,
                        "考点 " + path + " 不属于 " + examType + " 大纲（" + sourceCode + "）");
            }
            ids.add(kp.getId());
        }
        return ids;
    }

    private String buildAnalysis(JsonNode node, int qType, JsonNode steps) {
        Map<String, Object> analysis = new LinkedHashMap<>();
        analysis.put("source", text(node, "analysisSource"));
        analysis.put("rawLatex", normalizeNewline(text(node, "analysis")));
        analysis.put("steps", parseSteps(steps));
        analysis.put("pitfalls", splitLines(text(node, "pitfalls")));
        analysis.put("keyExpressionCandidates", splitLines(text(node, "key_point")));
        analysis.put("wrongOptions", splitLines(text(node, "wrong_options")));
        analysis.put("template", null);
        return JsonUtils.toJson(analysis);
    }

    private List<Map<String, Object>> parseSteps(JsonNode steps) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (steps == null || !steps.isArray()) {
            return list;
        }
        for (JsonNode step : steps) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("seq", step.path("seq").asInt());
            item.put("action", text(step, "action"));
            item.put("rationale", text(step, "rationale"));
            item.put("latex", text(step, "latex"));
            item.put("keyExpression", text(step, "keyExpression"));
            item.put("expectedMs", step.hasNonNull("expectedMs") ? step.get("expectedMs").asInt() : null);
            list.add(item);
        }
        return list;
    }

    private String buildTags(JsonNode node, int year) {
        Map<String, Object> tags = new LinkedHashMap<>();
        JsonNode options = node.get("options");
        if (options != null && options.isObject() && !options.isEmpty()) {
            tags.put("options", JsonUtils.parse(options.toString(),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
            }));
        }
        if (node.hasNonNull("difficulty") && node.get("difficulty").asDouble() != 0) {
            tags.put("difficulty", node.get("difficulty").asDouble());
        }
        if (node.hasNonNull("id")) {
            tags.put("sourceFileId", node.get("id").asLong());
        }
        if (year < 2009) {
            tags.put("era", "PRE_2009");
        }
        return tags.isEmpty() ? null : JsonUtils.toJson(tags);
    }

    private BizException reject(String fileName, Long operatorId, int total, List<String> hard,
                                List<String> soft, List<Map<String, Object>> byQuestion, String eraWarning) {
        ImportBatch batch = new ImportBatch();
        batch.setFileName(fileName);
        batch.setOperatorId(operatorId);
        batch.setTotal(total);
        batch.setSuccess(0);
        batch.setFailed(total);
        batch.setStatus("REJECTED");
        Map<String, Object> log = new LinkedHashMap<>();
        log.put("hard", hard);
        log.put("soft", soft);
        log.put("byQuestion", byQuestion);
        batch.setErrorLog(JsonUtils.toJson(log));
        batchMapper.insert(batch);

        Map<String, Object> pending = new LinkedHashMap<>();
        pending.put("batchName", fileName);
        pending.put("accepted", 0);
        pending.put("rejected", total);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("hard", hard);
        detail.put("soft", soft);
        detail.put("byQuestion", byQuestion);
        detail.put("eraWarning", eraWarning);
        pending.put("pending", detail);
        return new BizException(ErrorCode.IMPORT_INVALID, "题源源格式校验未通过 / 必补项缺失", pending);
    }

    public Map<String, Object> batches(int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        var result = batchMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(safePage, safeSize),
                Wrappers.<ImportBatch>lambdaQuery().orderByDesc(ImportBatch::getId));
        List<Map<String, Object>> list = new ArrayList<>();
        for (ImportBatch batch : result.getRecords()) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", batch.getId());
            map.put("fileName", batch.getFileName());
            map.put("operatorId", batch.getOperatorId());
            map.put("total", batch.getTotal());
            map.put("success", batch.getSuccess());
            map.put("failed", batch.getFailed());
            map.put("status", batch.getStatus());
            map.put("errorLog", batch.getErrorLog());
            map.put("createdAt", batch.getCreatedAt());
            list.add(map);
        }
        return Map.of("list", list, "total", result.getTotal(), "page", safePage, "size", safeSize,
                "pages", result.getPages());
    }

    private String cleanStem(String stem) {
        String cleaned = normalizeNewline(stem)
                .replaceAll("\\\\rule\\{[^}]*\\}\\{[^}]*\\}", "\\\\underline{\\\\qquad}");
        for (String unsupported : UNSUPPORTED_LATEX) {
            if (cleaned.contains(unsupported)) {
                throw new BizException(ErrorCode.IMPORT_INVALID, "题干包含 KaTeX 不支持的 LaTeX 命令：" + unsupported);
            }
        }
        return cleaned;
    }

    private String stripDollar(String answer) {
        String s = normalizeNewline(answer).trim();
        while (s.startsWith("$") && s.endsWith("$") && s.length() > 1) {
            s = s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    private String normalizeNewline(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private List<String> splitLines(String text) {
        List<String> list = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return list;
        }
        for (String line : normalizeNewline(text).split("[\\n；;]")) {
            if (!line.isBlank()) {
                list.add(line.trim());
            }
        }
        return list;
    }

    private List<String> stringList(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node != null && node.isArray()) {
            node.forEach(item -> {
                if (!item.asText().isBlank()) {
                    list.add(item.asText());
                }
            });
        }
        return list;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText("").trim();
    }

    private String sourceCode(String examType, int year, int index) {
        String num = switch (examType) {
            case "NUM2" -> "num2";
            case "NUM3" -> "num3";
            default -> "num1";
        };
        return year + "-" + num + "-Q" + index;
    }

    private String eraWarning(Integer year) {
        if (year != null && year < 2009) {
            return "year=" + year + " < 2009，标记 PRE_2009，不纳入考频统计、applicable_exams 匹配与计划 ROI";
        }
        return null;
    }
}
