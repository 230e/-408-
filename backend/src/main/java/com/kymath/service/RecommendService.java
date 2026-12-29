package com.kymath.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.domain.entity.RecommendLog;
import com.kymath.mapper.RecommendLogMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 可解释推荐（API §3.9 / 设计 §3.6.18）：理由由 Java 侧确定性规则产出并落 recommend_log，
 * 数值唯一真源；LLM 只转述不得改写。提供按 logId 取原值与回写采纳标记。
 */
@Service
public class RecommendService {

    private final RecommendLogMapper logMapper;

    public RecommendService(RecommendLogMapper logMapper) {
        this.logMapper = logMapper;
    }

    /**
     * 写入一条确定性推荐理由，返回 recommend_log.id。
     */
    public Long log(Long userId, String action, Long kpId, String ruleCode,
                    Map<String, Object> reason, List<String> citations) {
        RecommendLog log = new RecommendLog();
        log.setUserId(userId);
        log.setAction(action);
        log.setKpId(kpId);
        log.setRuleCode(ruleCode);
        log.setReasonJson(JsonUtils.toJson(reason));
        log.setCitations(citations == null || citations.isEmpty() ? null : JsonUtils.toJson(citations));
        log.setCreatedAt(LocalDateTime.now());
        logMapper.insert(log);
        return log.getId();
    }

    public Map<String, Object> reason(Long userId, Long logId) {
        RecommendLog log = loadOwned(userId, logId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("logId", log.getId());
        if (log.getReasonJson() != null) {
            Map<String, Object> reason = JsonUtils.parse(log.getReasonJson(),
                    new TypeReference<Map<String, Object>>() {
                    });
            if (reason != null) {
                data.putAll(reason);
            }
        }
        data.putIfAbsent("action", log.getAction());
        data.putIfAbsent("kpId", log.getKpId());
        data.putIfAbsent("ruleCode", log.getRuleCode());
        if (!data.containsKey("citations") && log.getCitations() != null) {
            data.put("citations", JsonUtils.parse(log.getCitations(), new TypeReference<List<String>>() {
            }));
        }
        data.put("adopted", log.getAdopted() != null && log.getAdopted() == 1);
        return data;
    }

    public Map<String, Object> adopt(Long userId, Long logId) {
        RecommendLog log = loadOwned(userId, logId);
        log.setAdopted(1);
        logMapper.updateById(log);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("logId", log.getId());
        data.put("adopted", true);
        return data;
    }

    private RecommendLog loadOwned(Long userId, Long logId) {
        RecommendLog log = logMapper.selectById(logId);
        if (log == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "推荐记录不存在");
        }
        if (!Objects.equals(log.getUserId(), userId)) {
            throw new BizException(ErrorCode.FORBIDDEN_RESOURCE);
        }
        return log;
    }
}
