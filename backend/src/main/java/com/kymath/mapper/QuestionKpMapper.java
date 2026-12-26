package com.kymath.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kymath.domain.entity.QuestionKp;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;

@Mapper
public interface QuestionKpMapper extends BaseMapper<QuestionKp> {

    @Insert("""
            INSERT INTO question_kp (question_id, kp_id, weight)
            VALUES (#{questionId}, #{kpId}, #{weight})
            ON DUPLICATE KEY UPDATE weight = VALUES(weight)
            """)
    int upsert(@Param("questionId") Long questionId, @Param("kpId") Long kpId, @Param("weight") BigDecimal weight);

    @Delete("DELETE FROM question_kp WHERE question_id = #{questionId}")
    int deleteByQuestion(@Param("questionId") Long questionId);
}
