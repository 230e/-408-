package com.kymath.mapper;

import com.kymath.domain.entity.UserQuestionFlag;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface UserQuestionFlagMapper {

    @Select("""
            SELECT user_id, question_id, flag_type, note, created_at FROM user_question_flag
            WHERE user_id = #{userId} AND flag_type = #{flagType}
            ORDER BY created_at DESC
            """)
    List<UserQuestionFlag> selectByUserType(@Param("userId") Long userId, @Param("flagType") String flagType);

    @Insert("""
            INSERT INTO user_question_flag (user_id, question_id, flag_type, note)
            VALUES (#{userId}, #{questionId}, #{flagType}, #{note})
            ON DUPLICATE KEY UPDATE note = VALUES(note), created_at = CURRENT_TIMESTAMP(3)
            """)
    int upsert(@Param("userId") Long userId, @Param("questionId") Long questionId,
               @Param("flagType") String flagType, @Param("note") String note);

    @Delete("""
            DELETE FROM user_question_flag
            WHERE user_id = #{userId} AND question_id = #{questionId} AND flag_type = #{flagType}
            """)
    int deleteFlag(@Param("userId") Long userId, @Param("questionId") Long questionId, @Param("flagType") String flagType);
}
