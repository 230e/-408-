package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.domain.entity.KnowledgeCard;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.NoteExport;
import com.kymath.domain.entity.UserProfile;
import com.kymath.dto.note.NoteRequest;
import com.kymath.mapper.KnowledgeCardMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.NoteExportMapper;
import com.kymath.mapper.UserProfileMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 我的笔记：基于 knowledge_card（卡片）与 note_export（导出记录）的最小读写接口。
 * AI 导出与答疑链路尚未接入，source=AI 的卡片由 AI 服务回流写入，本服务只负责用户维度读取与手写维护。
 */
@Service
public class NoteService {

    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("MM-dd");
    private static final int[] REVIEW_DAYS = {1, 3, 7, 15};

    private final KnowledgeCardMapper cardMapper;
    private final NoteExportMapper exportMapper;
    private final KnowledgePointMapper kpMapper;
    private final UserProfileMapper profileMapper;

    public NoteService(KnowledgeCardMapper cardMapper, NoteExportMapper exportMapper,
                       KnowledgePointMapper kpMapper, UserProfileMapper profileMapper) {
        this.cardMapper = cardMapper;
        this.exportMapper = exportMapper;
        this.kpMapper = kpMapper;
        this.profileMapper = profileMapper;
    }

    public List<Map<String, Object>> list(Long userId, String source) {
        List<KnowledgeCard> cards = cardMapper.selectList(Wrappers.<KnowledgeCard>lambdaQuery()
                .eq(KnowledgeCard::getUserId, userId)
                .eq(source != null && !source.isBlank(), KnowledgeCard::getSource, source)
                .orderByDesc(KnowledgeCard::getCreatedAt)
                .orderByDesc(KnowledgeCard::getId));
        Set<Long> kpIds = cards.stream().map(KnowledgeCard::getKpId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, KnowledgePoint> kpMap = new HashMap<>();
        if (!kpIds.isEmpty()) {
            for (KnowledgePoint kp : kpMapper.selectBatchIds(kpIds)) {
                kpMap.put(kp.getId(), kp);
            }
        }
        String examLabel = examLabelOf(userId);
        List<Map<String, Object>> list = new ArrayList<>();
        for (KnowledgeCard card : cards) {
            list.add(toMap(card, kpMap.get(card.getKpId()), examLabel));
        }
        return list;
    }

    @Transactional
    public Map<String, Object> create(Long userId, NoteRequest req) {
        if (req.getTitle() == null || req.getTitle().isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "笔记标题不能为空");
        }
        if (req.getTitle().trim().length() > 128) {
            throw new BizException(ErrorCode.PARAM_INVALID, "笔记标题最多 128 字");
        }
        KnowledgePoint kp = null;
        if (req.getKpId() != null) {
            kp = kpMapper.selectById(req.getKpId());
            if (kp == null) {
                throw new BizException(ErrorCode.NOT_FOUND, "考点不存在");
            }
        }
        KnowledgeCard card = new KnowledgeCard();
        card.setUserId(userId);
        card.setKpId(req.getKpId());
        card.setTitle(req.getTitle().trim());
        card.setSource("USER");
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("personal", req.getPersonal() == null ? "" : req.getPersonal());
        card.setContent(JsonUtils.toJson(content));
        cardMapper.insert(card);
        KnowledgeCard saved = cardMapper.selectById(card.getId());
        return toMap(saved, kp, examLabelOf(userId));
    }

    @Transactional
    public Map<String, Object> update(Long userId, Long id, NoteRequest req) {
        KnowledgeCard card = cardMapper.selectById(id);
        if (card == null || !Objects.equals(card.getUserId(), userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "笔记不存在");
        }
        if (req.getTitle() != null) {
            if (req.getTitle().isBlank()) {
                throw new BizException(ErrorCode.PARAM_INVALID, "笔记标题不能为空");
            }
            if (req.getTitle().trim().length() > 128) {
                throw new BizException(ErrorCode.PARAM_INVALID, "笔记标题最多 128 字");
            }
            card.setTitle(req.getTitle().trim());
        }
        if (req.getKpId() != null) {
            KnowledgePoint kp = kpMapper.selectById(req.getKpId());
            if (kp == null) {
                throw new BizException(ErrorCode.NOT_FOUND, "考点不存在");
            }
            card.setKpId(req.getKpId());
        }
        if (req.getPersonal() != null) {
            Map<String, Object> content = parseContent(card.getContent());
            content.put("personal", req.getPersonal());
            card.setContent(JsonUtils.toJson(content));
        }
        cardMapper.updateById(card);
        KnowledgePoint kp = card.getKpId() == null ? null : kpMapper.selectById(card.getKpId());
        return toMap(card, kp, examLabelOf(userId));
    }

    public List<Map<String, Object>> exports(Long userId) {
        List<NoteExport> rows = exportMapper.selectList(Wrappers.<NoteExport>lambdaQuery()
                .eq(NoteExport::getUserId, userId)
                .orderByDesc(NoteExport::getCreatedAt)
                .orderByDesc(NoteExport::getId)
                .last("LIMIT 10"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (NoteExport row : rows) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", row.getId());
            map.put("title", row.getTitle());
            map.put("exportType", row.getExportType());
            map.put("createdAt", row.getCreatedAt());
            list.add(map);
        }
        return list;
    }

    private Map<String, Object> toMap(KnowledgeCard card, KnowledgePoint kp, String examLabel) {
        Map<String, Object> content = parseContent(card.getContent());
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", card.getId());
        map.put("title", card.getTitle());
        map.put("kpId", card.getKpId());
        map.put("kpPath", kp == null ? "" : kp.getPath());
        map.put("kpName", kp == null ? "未挂载考点" : kp.getName());
        map.put("source", card.getSource() == null ? "USER" : card.getSource());
        map.put("exam", content.getOrDefault("exam", examLabel));
        map.put("createdAt", card.getCreatedAt());
        map.put("theorems", content.getOrDefault("theorems", List.of()));
        map.put("steps", content.getOrDefault("steps", List.of()));
        map.put("pitfalls", content.getOrDefault("pitfalls", List.of()));
        map.put("template", content.getOrDefault("template", ""));
        map.put("personal", content.getOrDefault("personal", ""));
        map.put("citations", content.getOrDefault("citations", List.of()));
        map.put("reviewDates", reviewDates(card.getCreatedAt()));
        return map;
    }

    private Map<String, Object> parseContent(String content) {
        if (content == null || content.isBlank()) {
            return new LinkedHashMap<>();
        }
        String trimmed = content.trim();
        if (trimmed.startsWith("{")) {
            try {
                Map<String, Object> map = JsonUtils.parse(trimmed, new TypeReference<Map<String, Object>>() {
                });
                if (map != null) {
                    return map;
                }
            } catch (RuntimeException ignored) {
                // 非 JSON 的纯文本按手写正文处理
            }
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("personal", content);
        return map;
    }

    private List<String> reviewDates(LocalDateTime createdAt) {
        List<String> list = new ArrayList<>();
        if (createdAt == null) {
            return list;
        }
        for (int day : REVIEW_DAYS) {
            list.add(createdAt.plusDays(day - 1).format(DAY_FMT) + "（第 " + day + " 天）");
        }
        return list;
    }

    private String examLabelOf(Long userId) {
        UserProfile profile = profileMapper.selectById(userId);
        String examType = profile == null || profile.getExamType() == null ? "NUM1" : profile.getExamType();
        return switch (examType) {
            case "NUM2" -> "数二";
            case "NUM3" -> "数三";
            default -> "数一";
        };
    }
}
