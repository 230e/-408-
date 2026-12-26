package com.kymath.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kymath.domain.entity.Question;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuestionMapper extends BaseMapper<Question> {

    @Select("""
            SELECT kp_id FROM question_kp WHERE question_id = #{questionId}
            ORDER BY weight DESC, kp_id ASC
            """)
    List<Long> selectKpIds(@Param("questionId") Long questionId);

    @Select("""
            SELECT q.* FROM question q
            JOIN question_kp qk ON qk.question_id = q.id
            WHERE qk.kp_id = #{kpId}
              AND (#{examType} IS NULL OR q.exam_type = #{examType})
              AND (#{year} IS NULL OR q.year = #{year})
            ORDER BY q.year DESC, q.q_no ASC
            """)
    List<Question> selectByKp(@Param("kpId") Long kpId,
                              @Param("examType") String examType,
                              @Param("year") Integer year);
}
