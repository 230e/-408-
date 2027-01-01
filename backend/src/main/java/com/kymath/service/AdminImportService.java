package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.springframework.data.redis.core.StringRedisTemplate;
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
    private static final Map<String, Integer> TYPE_TO_QTYPE = Map.ofEntries(
            Map.entry("选择", 1), Map.entry("选择题", 1),
            Map.entry("填空", 2), Map.entry("填空题", 2),
            Map.entry("解答", 3), Map.entry("解答题", 3),
            Map.entry("计算", 3), Map.entry("计算题", 3),
            Map.entry("证明", 3), Map.entry("证明题", 3));
    private static final List<String> UNSUPPORTED_LATEX = List.of(
            "\\includegraphics", "\\documentclass", "\\usepackage", "\\begin{document}");
    /** 题源未提供 kpPaths 时，按题干/解析关键词自动挂载三级考点（从具体到宽泛匹配）。 */
    private static final String[][] KP_RULES = {
            {"math/linear_algebra/determinant", "行列式"},
            {"math/linear_algebra/eigen", "特征值|特征向量|相似对角化|相似矩阵|可对角化"},
            {"math/linear_algebra/quadratic_form", "二次型|正定"},
            {"math/linear_algebra/linear_system", "线性方程组|基础解系|通解|非齐次线性方程"},
            {"math/linear_algebra/vector_group", "向量组|线性相关|线性无关|极大无关组|秩"},
            {"math/linear_algebra/matrix", "矩阵|逆矩阵|伴随矩阵|初等变换"},
            {"math/probability/multi_random_variable", "二维随机变量|联合分布|边缘分布"},
            {"math/probability/numeric_characteristic", "期望|方差|协方差|相关系数"},
            {"math/probability/random_variable", "随机变量|分布函数|概率密度|分布律"},
            {"math/probability/statistics", "样本|统计量|矩估计|最大似然|置信区间|假设检验"},
            {"math/probability/lln_clt", "大数定律|中心极限定理"},
            {"math/probability/event", "概率|条件概率|相互独立|贝叶斯|全概率"},
            {"math/calculus/ode", "微分方程|通解|特解|特征方程"},
            {"math/calculus/series", "级数|收敛半径|收敛域|幂级数|傅里叶"},
            {"math/calculus/line_surface_integral", "曲线积分|曲面积分|格林公式|高斯公式|斯托克斯"},
            {"math/calculus/vector_geometry", "空间解析几何|向量代数|平面方程|直线方程|曲面"},
            {"math/calculus/multivariable", "偏导|全微分|二重积分|三重积分|重积分|多元函数|偏导数"},
            {"math/calculus/limit", "极限|无穷小|连续|间断|\\lim|等价无穷"},
            {"math/calculus/integral", "积分|原函数|不定积分|定积分|\\int"},
            {"math/calculus/differential", "导数|微分|极值|拐点|中值定理|洛必达|切线|单调|渐近线"}
    };
    private static final String DEFAULT_ANALYSIS_SOURCE = "题源文件导入";

    private final QuestionMapper questionMapper;
    private final QuestionKpMapper questionKpMapper;
    private final KnowledgePointMapper kpMapper;
    private final PaperMapper paperMapper;
    private final ImportBatchMapper batchMapper;
    private final TransactionTemplate transactionTemplate;
    private final StringRedisTemplate redis;

    public AdminImportService(QuestionMapper questionMapper, QuestionKpMapper questionKpMapper,
                              KnowledgePointMapper kpMapper, PaperMapper paperMapper,
                              ImportBatchMapper batchMapper, TransactionTemplate transactionTemplate,
                              StringRedisTemplate redis) {
        this.questionMapper = questionMapper;
        this.questionKpMapper = questionKpMapper;
        this.kpMapper = kpMapper;
        this.paperMapper = paperMapper;
        this.batchMapper = batchMapper;
        this.transactionTemplate = transactionTemplate;
        this.redis = redis;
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
            if (qType == null && type.endsWith("题")) {
                qType = TYPE_TO_QTYPE.get(type.substring(0, type.length() - 1));
            }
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
                addSoft(softGlobal, "analysisSource（未提供，已记为「" + DEFAULT_ANALYSIS_SOURCE + "」）");
            }
            List<String> kpPaths = stringList(node.get("kpPaths"));
            if (kpPaths.isEmpty()) {
                kpPaths = inferKpPaths(node, examType);
                addSoft(softGlobal, "kpPaths（未提供，已按题干关键词自动匹配考点）");
            }
            JsonNode steps = node.get("analysisSteps");
            if (qType != null && qType == 3) {
                if (steps == null || !steps.isArray() || steps.isEmpty()) {
                    steps = buildFallbackSteps(node);
                    addSoft(softGlobal, "analysisSteps（未提供，已自动折叠为 1 步完整解答）");
                } else {
                    for (JsonNode step : steps) {
                        if (text(step, "keyExpression").isBlank()) {
                            missing.add("analysis.steps[].keyExpression");
                            break;
                        }
                    }
                }
            }
            if (!node.hasNonNull("score")) {
                addSoft(softGlobal, "score（未提供，已置空）");
            }
            if (node.hasNonNull("difficulty") && node.get("difficulty").asDouble() == 0) {
                addSoft(softGlobal, "difficulty（源值 0 已置空）");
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
        if (softGlobal.isEmpty()) {
            batch.setErrorLog(null);
        } else {
            Map<String, Object> log = new LinkedHashMap<>();
            log.put("soft", softGlobal);
            String eraMsg = eraWarning(year);
            if (eraMsg != null) {
                log.put("eraWarning", eraMsg);
            }
            batch.setErrorLog(JsonUtils.toJson(log));
        }
        batchMapper.updateById(batch);
        // 导入新题后热力图缓存失效，避免 24h 内仍展示旧聚合
        Set<String> heatmapKeys = redis.keys("cache:heatmap:*");
        if (heatmapKeys != null && !heatmapKeys.isEmpty()) {
            redis.delete(heatmapKeys);
        }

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
        String source = text(node, "analysisSource");
        analysis.put("source", source.isBlank() ? DEFAULT_ANALYSIS_SOURCE : source);
        analysis.put("rawLatex", normalizeNewline(text(node, "analysis")));
        analysis.put("steps", parseSteps(steps));
        analysis.put("pitfalls", stringLines(node.get("pitfalls")));
        analysis.put("keyExpressionCandidates", stringLines(node.get("key_point")));
        analysis.put("wrongOptions", stringLines(node.get("wrong_options")));
        analysis.put("template", null);
        return JsonUtils.toJson(analysis);
    }

    /**
     * 题源未提供 kpPaths 时按关键词推断考点；推断结果不适用于当前科类则回退到根节点 math。
     */
    private List<String> inferKpPaths(JsonNode node, String examType) {
        String haystack = text(node, "stem") + "\n" + text(node, "analysis") + "\n" + text(node, "key_point");
        int mask = PlanService.examMask(examType);
        for (String[] rule : KP_RULES) {
            boolean hit = false;
            for (String keyword : rule[1].split("\\|")) {
                if (!keyword.isBlank() && haystack.contains(keyword)) {
                    hit = true;
                    break;
                }
            }
            if (!hit) {
                continue;
            }
            KnowledgePoint kp = kpMapper.selectOne(Wrappers.<KnowledgePoint>lambdaQuery()
                    .eq(KnowledgePoint::getPath, rule[0]));
            if (kp != null && (kp.getApplicableExams() & mask) != 0) {
                return List.of(rule[0]);
            }
        }
        return List.of("math");
    }

    /**
     * 解答题未提供 analysisSteps 时折叠为 1 步完整解答，关键结论取标准答案（去 $），保证可在线提交。
     */
    private JsonNode buildFallbackSteps(JsonNode node) {
        ObjectNode step = JsonNodeFactory.instance.objectNode();
        step.put("seq", 1);
        step.put("action", "完整解答");
        step.put("rationale", "");
        step.put("latex", normalizeNewline(text(node, "analysis")));
        step.put("keyExpression", stripDollar(text(node, "answer")));
        return JsonNodeFactory.instance.arrayNode().add(step);
    }

    private List<String> stringLines(JsonNode value) {
        List<String> list = new ArrayList<>();
        if (value == null || value.isNull()) {
            return list;
        }
        if (value.isArray()) {
            value.forEach(item -> {
                String line = item.asText("").trim();
                if (!line.isBlank()) {
                    list.add(line);
                }
            });
            return list;
        }
        if (value.isObject()) {
            value.fields().forEachRemaining(entry -> {
                String line = entry.getValue().asText("").trim();
                if (!line.isBlank()) {
                    list.add(entry.getKey() + ". " + line);
                }
            });
            return list;
        }
        return splitLines(value.asText(""));
    }

    private void addSoft(List<String> softGlobal, String warning) {
        if (!softGlobal.contains(warning)) {
            softGlobal.add(warning);
        }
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
