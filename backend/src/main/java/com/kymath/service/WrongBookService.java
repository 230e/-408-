package com.kymath.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.PageResult;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.WrongBook;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.WrongBookMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class WrongBookService {

    private final WrongBookMapper wrongBookMapper;
    private final QuestionMapper questionMapper;

    public WrongBookService(WrongBookMapper wrongBookMapper, QuestionMapper questionMapper) {
        this.wrongBookMapper = wrongBookMapper;
        this.questionMapper = questionMapper;
    }

    public PageResult<Map<String, Object>> list(Long userId, Long kpId, Integer cleared, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        LambdaQueryWrapper<WrongBook> query = Wrappers.<WrongBook>lambdaQuery()
                .eq(WrongBook::getUserId, userId)
                .eq(kpId != null, WrongBook::getKpId, kpId)
                .eq(cleared != null, WrongBook::getCleared, cleared)
                .orderByDesc(WrongBook::getLastWrongAt);
        IPage<WrongBook> result = wrongBookMapper.selectPage(new Page<>(safePage, safeSize), query);
        List<Map<String, Object>> list = new ArrayList<>();
        for (WrongBook wrongBook : result.getRecords()) {
            Question question = questionMapper.selectById(wrongBook.getQuestionId());
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", wrongBook.getId());
            map.put("questionId", wrongBook.getQuestionId());
            map.put("sourceCode", question == null ? null : question.getSourceCode());
            map.put("year", question == null ? null : question.getYear());
            map.put("qNo", question == null ? null : question.getQNo());
            map.put("qType", question == null ? null : question.getQType());
            map.put("stem", question == null ? null : question.getStem());
            map.put("wrongType", wrongBook.getWrongType());
            map.put("kpId", wrongBook.getKpId());
            map.put("reviewCount", wrongBook.getReviewCount());
            map.put("cleared", wrongBook.getCleared() != null && wrongBook.getCleared() == 1);
            map.put("lastWrongAt", wrongBook.getLastWrongAt());
            list.add(map);
        }
        return PageResult.of(list, result.getTotal(), safePage, safeSize);
    }

    /**
     * 软删除：标记 cleared，保留审计数据。
     */
    public void clear(Long userId, Long id) {
        WrongBook wrongBook = wrongBookMapper.selectById(id);
        if (wrongBook == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "错题记录不存在");
        }
        if (!wrongBook.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN_RESOURCE);
        }
        wrongBook.setCleared(1);
        wrongBookMapper.updateById(wrongBook);
    }
}
