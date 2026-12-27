package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.UserProfile;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.StatsMapper;
import com.kymath.mapper.UserProfileMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 真题考点热力图（API §3.13）：年份 × 考点矩阵 + 分值气泡，缓存 cache:heatmap:{examType} 24h。
 */
@Service
public class StatsService {

    private static final String CACHE_PREFIX = "cache:heatmap:";
    private static final Duration CACHE_TTL = Duration.ofHours(24);

    private final StatsMapper statsMapper;
    private final KnowledgePointMapper kpMapper;
    private final UserProfileMapper profileMapper;
    private final StringRedisTemplate redis;

    public StatsService(StatsMapper statsMapper, KnowledgePointMapper kpMapper,
                        UserProfileMapper profileMapper, StringRedisTemplate redis) {
        this.statsMapper = statsMapper;
        this.kpMapper = kpMapper;
        this.profileMapper = profileMapper;
        this.redis = redis;
    }

    public Map<String, Object> heatmap(Long userId, String examType, Integer yearFrom, Integer yearTo, Integer kpLevel) {
        String type = normalizeExamType(userId, examType);
        int level = kpLevel == null ? 3 : kpLevel;
        if (level < 1 || level > 3) {
            throw new BizException(ErrorCode.PARAM_INVALID, "kpLevel 仅支持 1~3");
        }
        if (yearFrom != null && yearTo != null && yearFrom > yearTo) {
            throw new BizException(ErrorCode.PARAM_INVALID, "yearFrom 不能大于 yearTo");
        }
        String cacheKey = CACHE_PREFIX + type + ":" + level + ":"
                + (yearFrom == null ? "" : yearFrom) + ":" + (yearTo == null ? "" : yearTo);
        String cached = redis.opsForValue().get(cacheKey);
        if (cached != null) {
            return JsonUtils.parse(cached, new TypeReference<Map<String, Object>>() {
            });
        }

        int mask = PlanService.examMask(type);
        List<KnowledgePoint> kps = kpMapper.selectList(Wrappers.<KnowledgePoint>lambdaQuery()
                .eq(KnowledgePoint::getLevel, level)
                .apply("(applicable_exams & {0}) > 0", mask)
                .orderByAsc(KnowledgePoint::getSortNo)
                .orderByAsc(KnowledgePoint::getId));
        List<Map<String, Object>> kpRows = new ArrayList<>();
        for (KnowledgePoint kp : kps) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kpId", kp.getId());
            row.put("name", kp.getName());
            row.put("examFrequency", kp.getExamFrequency());
            kpRows.add(row);
        }

        List<Integer> years = statsMapper.selectYears(type, yearFrom, yearTo);
        List<Map<String, Object>> cells = new ArrayList<>();
        for (Map<String, Object> raw : statsMapper.selectCells(type, level, mask, yearFrom, yearTo)) {
            Map<String, Object> cell = new LinkedHashMap<>();
            cell.put("year", ((Number) raw.get("year")).intValue());
            cell.put("kpId", ((Number) raw.get("kpId")).longValue());
            cell.put("count", ((Number) raw.get("cnt")).intValue());
            BigDecimal score = raw.get("score") == null
                    ? BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP)
                    : new BigDecimal(raw.get("score").toString()).setScale(1, RoundingMode.HALF_UP);
            cell.put("score", score);
            cell.put("scoreEstimated", raw.get("estCnt") != null && ((Number) raw.get("estCnt")).longValue() > 0);
            List<Long> qids = new ArrayList<>();
            Object qidsRaw = raw.get("qids");
            if (qidsRaw != null && !qidsRaw.toString().isBlank()) {
                for (String part : qidsRaw.toString().split(",")) {
                    qids.add(Long.parseLong(part.trim()));
                }
            }
            cell.put("questionIds", qids);
            cells.add(cell);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("examType", type);
        data.put("kpLevel", level);
        data.put("years", years);
        data.put("kps", kpRows);
        data.put("cells", cells);
        redis.opsForValue().set(cacheKey, JsonUtils.toJson(data), CACHE_TTL);
        return data;
    }

    private String normalizeExamType(Long userId, String examType) {
        if (examType != null && !examType.isBlank()) {
            if (!examType.matches("NUM1|NUM2|NUM3")) {
                throw new BizException(ErrorCode.PARAM_INVALID, "examType 仅支持 NUM1/NUM2/NUM3");
            }
            return examType;
        }
        UserProfile profile = profileMapper.selectById(userId);
        return profile == null || profile.getExamType() == null ? "NUM1" : profile.getExamType();
    }
}
