package com.kymath.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.kymath.domain.entity.Attempt;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AttemptMapper extends BaseMapper<Attempt> {

    @Select("""
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(correct = 1), 0) AS correctCount,
                   COALESCE(SUM(correct = 0), 0) AS wrongCount,
                   COUNT(DISTINCT question_id) AS questionCount,
                   COUNT(DISTINCT DATE(created_at)) AS activeDays
            FROM attempt
            WHERE user_id = #{userId} AND created_at >= #{from} AND created_at < #{to}
            """)
    Map<String, Object> selectWeekSummary(@Param("userId") Long userId,
                                          @Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to);

    @Select("""
            SELECT wrong_type AS wrongType, COUNT(*) AS cnt
            FROM attempt
            WHERE user_id = #{userId} AND created_at >= #{from} AND created_at < #{to}
              AND wrong_type IS NOT NULL
            GROUP BY wrong_type
            """)
    List<Map<String, Object>> selectWeekWrongTypeDist(@Param("userId") Long userId,
                                                      @Param("from") LocalDateTime from,
                                                      @Param("to") LocalDateTime to);

    @Select("""
            SELECT DISTINCT DATE(created_at) FROM attempt
            WHERE user_id = #{userId}
            ORDER BY DATE(created_at) DESC
            """)
    List<LocalDate> selectActiveDates(@Param("userId") Long userId);

    @Select("""
            SELECT COUNT(DISTINCT question_id) FROM attempt
            WHERE user_id = #{userId} AND created_at >= #{from} AND created_at < #{to}
            """)
    long countDistinctQuestions(@Param("userId") Long userId,
                                @Param("from") LocalDateTime from,
                                @Param("to") LocalDateTime to);

    @Select("""
            SELECT DATE(created_at) AS d, COUNT(DISTINCT question_id) AS cnt
            FROM attempt
            WHERE user_id = #{userId} AND created_at >= #{from} AND created_at < #{to}
            GROUP BY DATE(created_at)
            """)
    List<Map<String, Object>> countDailyQuestions(@Param("userId") Long userId,
                                                  @Param("from") LocalDateTime from,
                                                  @Param("to") LocalDateTime to);

    @Select("SELECT DISTINCT question_id FROM attempt WHERE user_id = #{userId}")
    List<Long> selectAttemptedQuestionIds(@Param("userId") Long userId);

    @Select("""
            SELECT id, user_id, question_id, correct, cost_ms, wrong_type, self_rating, answer_snapshot,
                   step_results, step_pass_rate, stuck_step_no, next_action, created_at
            FROM attempt WHERE user_id = #{userId} AND question_id = #{questionId}
            ORDER BY created_at DESC, id DESC LIMIT 1
            """)
    com.kymath.domain.entity.Attempt selectLastAttempt(@Param("userId") Long userId,
                                                       @Param("questionId") Long questionId);

    @Select("""
            SELECT COUNT(*) FROM attempt WHERE user_id = #{userId} AND question_id = #{questionId}
            """)
    long countByUserAndQuestion(@Param("userId") Long userId, @Param("questionId") Long questionId);

    @Select("""
            SELECT q.kp_id AS kpId, COUNT(*) AS cnt
            FROM attempt a
            JOIN question_kp q ON q.question_id = a.question_id
            WHERE a.user_id = #{userId} AND a.created_at >= #{from}
            GROUP BY q.kp_id
            ORDER BY cnt DESC
            LIMIT 5
            """)
    List<Map<String, Object>> selectWeekTopKp(@Param("userId") Long userId,
                                              @Param("from") LocalDateTime from);

    @Select("""
            SELECT a.wrong_type AS wrongType, COUNT(*) AS cnt
            FROM attempt a
            JOIN question_kp qk ON qk.question_id = a.question_id
            WHERE a.user_id = #{userId} AND qk.kp_id = #{kpId} AND a.wrong_type IS NOT NULL
            GROUP BY a.wrong_type
            """)
    List<Map<String, Object>> selectWrongTypeDistByKp(@Param("userId") Long userId,
                                                      @Param("kpId") Long kpId);
}
