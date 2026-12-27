package com.kymath.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kymath.domain.entity.MockExamItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MockExamItemMapper extends BaseMapper<MockExamItem> {

    /**
     * 模考屏蔽：该题是否属于当前用户进行中（RUNNING）的模考场次。
     */
    @Select("""
            SELECT COUNT(*) FROM mock_exam_item i
            JOIN mock_exam e ON i.mock_id = e.id
            WHERE e.user_id = #{userId} AND e.status = 'RUNNING' AND i.question_id = #{questionId}
            """)
    long countRunningByQuestion(@Param("userId") Long userId, @Param("questionId") Long questionId);
}
