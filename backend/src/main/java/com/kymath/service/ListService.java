package com.kymath.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.PageResult;
import com.kymath.domain.entity.Attempt;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.QuestionList;
import com.kymath.domain.entity.QuestionListItem;
import com.kymath.domain.entity.UserProfile;
import com.kymath.domain.entity.UserQuestionFlag;
import com.kymath.dto.list.FlagRequest;
import com.kymath.dto.list.ListItemsRequest;
import com.kymath.dto.list.ListRequest;
import com.kymath.mapper.AttemptMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.QuestionListMapper;
import com.kymath.mapper.QuestionListItemMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.UserProfileMapper;
import com.kymath.mapper.UserQuestionFlagMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 题单与二刷（API §3.15）：自定义题单、收藏 / 二刷标记。
 * 行级归属校验：越权访问题单 → 3004；单题单上限 200 → 3005；加题按当前科类大纲校验 → 3002。
 */
@Service
public class ListService {

    private static final int LIST_LIMIT = 200;
    private static final Set<String> FLAG_TYPES = Set.of("FAVORITE", "REDO", "MISSED");

    private final QuestionListMapper listMapper;
    private final QuestionListItemMapper itemMapper;
    private final UserQuestionFlagMapper flagMapper;
    private final QuestionMapper questionMapper;
    private final KnowledgePointMapper kpMapper;
    private final AttemptMapper attemptMapper;
    private final UserProfileMapper profileMapper;

    public ListService(QuestionListMapper listMapper, QuestionListItemMapper itemMapper,
                       UserQuestionFlagMapper flagMapper, QuestionMapper questionMapper,
                       KnowledgePointMapper kpMapper, AttemptMapper attemptMapper,
                       UserProfileMapper profileMapper) {
        this.listMapper = listMapper;
        this.itemMapper = itemMapper;
        this.flagMapper = flagMapper;
        this.questionMapper = questionMapper;
        this.kpMapper = kpMapper;
        this.attemptMapper = attemptMapper;
        this.profileMapper = profileMapper;
    }

    public List<Map<String, Object>> lists(Long userId) {
        List<QuestionList> lists = listMapper.selectList(Wrappers.<QuestionList>lambdaQuery()
                .eq(QuestionList::getUserId, userId)
                .orderByDesc(QuestionList::getId));
        Set<Long> attempted = new HashSet<>(attemptMapper.selectAttemptedQuestionIds(userId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (QuestionList list : lists) {
            List<QuestionListItem> items = itemMapper.selectByList(list.getId());
            List<Long> qids = items.stream().map(QuestionListItem::getQuestionId).toList();
            long done = qids.stream().filter(attempted::contains).count();
            List<String> sample = new ArrayList<>();
            if (!qids.isEmpty()) {
                Map<Long, Question> qMap = questionMap(qids);
                for (int i = 0; i < Math.min(3, items.size()); i++) {
                    Question question = qMap.get(items.get(i).getQuestionId());
                    if (question != null) {
                        sample.add(question.getSourceCode());
                    }
                }
            }
            out.add(listMap(list, qids.size(), done, sample));
        }
        return out;
    }

    public Map<String, Object> create(Long userId, ListRequest req) {
        QuestionList list = new QuestionList();
        list.setUserId(userId);
        list.setName(req.name().trim());
        list.setDescription(req.description());
        listMapper.insert(list);
        return listMap(list, 0, 0, List.of());
    }

    public Map<String, Object> update(Long userId, Long id, ListRequest req) {
        QuestionList list = owned(userId, id);
        list.setName(req.name().trim());
        list.setDescription(req.description());
        listMapper.updateById(list);
        return listMap(list, itemMapper.countByList(id), 0, List.of());
    }

    @Transactional
    public void delete(Long userId, Long id) {
        owned(userId, id);
        itemMapper.deleteByList(id);
        listMapper.deleteById(id);
    }

    public Map<String, Object> items(Long userId, Long id, int page, int size) {
        QuestionList list = owned(userId, id);
        List<QuestionListItem> all = itemMapper.selectByList(id);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(size, 1), 100);
        int from = (safePage - 1) * safeSize;
        int to = Math.min(all.size(), from + safeSize);
        List<QuestionListItem> slice = from >= all.size() ? List.of() : all.subList(from, to);
        List<Long> qids = all.stream().map(QuestionListItem::getQuestionId).toList();
        Map<Long, Question> qMap = questionMap(qids);
        Set<Long> attempted = new HashSet<>(attemptMapper.selectAttemptedQuestionIds(userId));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (QuestionListItem item : slice) {
            Question q = qMap.get(item.getQuestionId());
            if (q == null) {
                continue;
            }
            Attempt last = attemptMapper.selectLastAttempt(userId, q.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionId", q.getId());
            row.put("sourceCode", q.getSourceCode());
            row.put("year", q.getYear());
            row.put("examType", q.getExamType());
            row.put("qNo", q.getQNo());
            row.put("qType", q.getQType());
            row.put("kpNames", kpNames(q.getId()));
            row.put("attempted", attempted.contains(q.getId()));
            row.put("lastCorrect", last == null ? null : last.getCorrect());
            row.put("lastAttemptAt", last == null ? null : last.getCreatedAt());
            rows.add(row);
        }
        Map<String, Object> listInfo = new LinkedHashMap<>();
        listInfo.put("id", list.getId());
        listInfo.put("name", list.getName());
        listInfo.put("description", list.getDescription());
        listInfo.put("count", all.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", listInfo);
        result.put("page", PageResult.of(rows, all.size(), safePage, safeSize));
        return result;
    }

    @Transactional
    public Map<String, Object> addItems(Long userId, Long id, ListItemsRequest req) {
        owned(userId, id);
        UserProfile profile = profileMapper.selectById(userId);
        List<Long> ids = req.questionIds().stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "questionIds 不能为空");
        }
        long current = itemMapper.countByList(id);
        if (current + ids.size() > LIST_LIMIT) {
            throw new BizException(ErrorCode.LIST_ITEM_LIMIT, "单个题单最多 " + LIST_LIMIT + " 题");
        }
        Map<Long, Question> qMap = questionMap(ids);
        for (Long qid : ids) {
            Question q = qMap.get(qid);
            if (q == null) {
                throw new BizException(ErrorCode.QUESTION_NOT_FOUND);
            }
            if (profile != null && profile.getExamType() != null && q.getExamType() != null
                    && !profile.getExamType().equals(q.getExamType())) {
                throw new BizException(ErrorCode.KP_NOT_IN_EXAM, "题目不属于当前科类大纲：" + q.getSourceCode());
            }
        }
        int sortNo = (int) current;
        int added = 0;
        for (Long qid : ids) {
            added += itemMapper.insertItem(id, qid, sortNo++);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("added", added);
        result.put("count", itemMapper.countByList(id));
        return result;
    }

    public void removeItem(Long userId, Long id, Long questionId) {
        owned(userId, id);
        itemMapper.deleteItem(id, questionId);
    }

    public Map<String, Object> setFlag(Long userId, Long questionId, FlagRequest req) {
        String type = normalizeFlag(req.flagType());
        Question q = questionMapper.selectById(questionId);
        if (q == null) {
            throw new BizException(ErrorCode.QUESTION_NOT_FOUND);
        }
        flagMapper.upsert(userId, questionId, type, req.note());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("questionId", questionId);
        result.put("flagType", type);
        result.put("note", req.note());
        return result;
    }

    public void removeFlag(Long userId, Long questionId, String flagType) {
        if (flagType == null || flagType.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "flagType 不能为空");
        }
        flagMapper.deleteFlag(userId, questionId, normalizeFlag(flagType));
    }

    public List<Map<String, Object>> flags(Long userId, String flagType) {
        if (flagType == null || flagType.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "flagType 不能为空");
        }
        String type = normalizeFlag(flagType);
        List<UserQuestionFlag> flags = flagMapper.selectByUserType(userId, type);
        List<Map<String, Object>> out = new ArrayList<>();
        for (UserQuestionFlag flag : flags) {
            Question q = questionMapper.selectById(flag.getQuestionId());
            if (q == null) {
                continue;
            }
            Attempt last = attemptMapper.selectLastAttempt(userId, q.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionId", q.getId());
            row.put("sourceCode", q.getSourceCode());
            row.put("year", q.getYear());
            row.put("examType", q.getExamType());
            row.put("qNo", q.getQNo());
            row.put("qType", q.getQType());
            row.put("kpNames", kpNames(q.getId()));
            row.put("flagType", flag.getFlagType());
            row.put("note", flag.getNote());
            row.put("flaggedAt", flag.getCreatedAt());
            row.put("lastCorrect", last == null ? null : last.getCorrect());
            row.put("lastAttemptAt", last == null ? null : last.getCreatedAt());
            out.add(row);
        }
        return out;
    }

    // ---------- 内部方法 ----------

    private QuestionList owned(Long userId, Long id) {
        QuestionList list = listMapper.selectById(id);
        if (list == null || !list.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.LIST_NOT_FOUND);
        }
        return list;
    }

    private String normalizeFlag(String flagType) {
        String type = flagType == null ? "" : flagType.trim().toUpperCase();
        if (!FLAG_TYPES.contains(type)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "flagType 仅支持 FAVORITE / REDO / MISSED");
        }
        return type;
    }

    private Map<Long, Question> questionMap(List<Long> ids) {
        Map<Long, Question> map = new HashMap<>();
        if (ids == null || ids.isEmpty()) {
            return map;
        }
        for (Question q : questionMapper.selectBatchIds(ids)) {
            map.put(q.getId(), q);
        }
        return map;
    }

    private List<String> kpNames(Long questionId) {
        List<Long> kpIds = questionMapper.selectKpIds(questionId);
        if (kpIds == null || kpIds.isEmpty()) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (KnowledgePoint kp : kpMapper.selectBatchIds(kpIds)) {
            if (kp.getName() != null) {
                names.add(kp.getName());
            }
        }
        return names;
    }

    private Map<String, Object> listMap(QuestionList list, long count, long done, List<String> sample) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", list.getId());
        map.put("name", list.getName());
        map.put("description", list.getDescription());
        map.put("count", count);
        map.put("doneCount", done);
        map.put("sample", sample);
        map.put("createdAt", list.getCreatedAt());
        return map;
    }
}
