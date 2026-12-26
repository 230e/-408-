package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.KpClosureMapper;
import com.kymath.mapper.MasteryMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 考点图谱：专题手风琴数据源，按 applicable_exams 位掩码过滤（API §3.3）。
 */
@Service
public class KpService {

    private static final String TREE_CACHE_PREFIX = "cache:kp:tree:";
    private static final Duration TREE_TTL = Duration.ofHours(1);

    private final KnowledgePointMapper kpMapper;
    private final KpClosureMapper closureMapper;
    private final MasteryMapper masteryMapper;
    private final StringRedisTemplate redis;

    public KpService(KnowledgePointMapper kpMapper, KpClosureMapper closureMapper,
                     MasteryMapper masteryMapper, StringRedisTemplate redis) {
        this.kpMapper = kpMapper;
        this.closureMapper = closureMapper;
        this.masteryMapper = masteryMapper;
        this.redis = redis;
    }

    public List<Map<String, Object>> tree(String examType) {
        String type = normalizeExamType(examType);
        String cacheKey = TREE_CACHE_PREFIX + type;
        String cached = redis.opsForValue().get(cacheKey);
        if (cached != null) {
            return JsonUtils.parse(cached, new TypeReference<List<Map<String, Object>>>() {
            });
        }
        int mask = PlanService.examMask(type);
        List<KnowledgePoint> all = kpMapper.selectList(Wrappers.<KnowledgePoint>lambdaQuery()
                .apply("(applicable_exams & {0}) > 0", mask)
                .orderByAsc(KnowledgePoint::getLevel)
                .orderByAsc(KnowledgePoint::getSortNo)
                .orderByAsc(KnowledgePoint::getId));
        List<Map<String, Object>> tree = buildTree(all);
        redis.opsForValue().set(cacheKey, JsonUtils.toJson(tree), TREE_TTL);
        return tree;
    }

    public Map<String, Object> detail(Long id) {
        KnowledgePoint kp = kpMapper.selectById(id);
        if (kp == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "考点不存在");
        }
        Map<String, Object> map = nodeMap(kp);
        Long childCount = kpMapper.selectCount(Wrappers.<KnowledgePoint>lambdaQuery()
                .eq(KnowledgePoint::getParentId, id));
        map.put("childCount", childCount);
        return map;
    }

    /**
     * 前置依赖补漏：沿 kp_closure 上溯，并带出当前用户各祖先的 p 值。
     */
    public List<Map<String, Object>> ancestors(Long userId, Long kpId, int maxDepth) {
        List<Map<String, Object>> rows = closureMapper.selectAncestors(kpId, maxDepth);
        for (Map<String, Object> row : rows) {
            Long ancestorId = ((Number) row.get("kpId")).longValue();
            var mastery = masteryMapper.selectOne(userId, ancestorId);
            row.put("p", mastery == null ? 0.20 : mastery.getP());
        }
        return rows;
    }

    public List<Map<String, Object>> frequency(String examType) {
        String type = normalizeExamType(examType);
        int mask = PlanService.examMask(type);
        List<KnowledgePoint> kps = kpMapper.selectList(Wrappers.<KnowledgePoint>lambdaQuery()
                .eq(KnowledgePoint::getLevel, 3)
                .apply("(applicable_exams & {0}) > 0", mask)
                .orderByDesc(KnowledgePoint::getExamFrequency));
        List<Map<String, Object>> list = new ArrayList<>();
        for (KnowledgePoint kp : kps) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("kpId", kp.getId());
            map.put("name", kp.getName());
            map.put("path", kp.getPath());
            map.put("examFrequency", kp.getExamFrequency());
            map.put("difficultyAvg", kp.getDifficultyAvg());
            map.put("applicableExams", kp.getApplicableExams());
            list.add(map);
        }
        return list;
    }

    private List<Map<String, Object>> buildTree(List<KnowledgePoint> all) {
        Map<Long, Map<String, Object>> nodes = new LinkedHashMap<>();
        for (KnowledgePoint kp : all) {
            Map<String, Object> node = nodeMap(kp);
            node.put("children", new ArrayList<Map<String, Object>>());
            nodes.put(kp.getId(), node);
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (KnowledgePoint kp : all) {
            Map<String, Object> node = nodes.get(kp.getId());
            Map<String, Object> parent = kp.getParentId() == null ? null : nodes.get(kp.getParentId());
            if (parent == null) {
                roots.add(node);
            } else {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parent.get("children");
                children.add(node);
            }
        }
        return roots;
    }

    private Map<String, Object> nodeMap(KnowledgePoint kp) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", kp.getId());
        map.put("name", kp.getName());
        map.put("level", kp.getLevel());
        map.put("path", kp.getPath());
        map.put("parentId", kp.getParentId());
        map.put("examFrequency", kp.getExamFrequency());
        map.put("difficultyAvg", kp.getDifficultyAvg());
        map.put("applicableExams", kp.getApplicableExams());
        map.put("summary", kp.getSummary());
        return map;
    }

    private String normalizeExamType(String examType) {
        if (examType == null || examType.isBlank()) {
            return "NUM1";
        }
        if (!examType.matches("NUM1|NUM2|NUM3")) {
            throw new BizException(ErrorCode.PARAM_INVALID, "examType 仅支持 NUM1/NUM2/NUM3");
        }
        return examType;
    }
}
