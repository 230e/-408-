package com.kymath.mapper;

import com.kymath.domain.entity.Mastery;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface MasteryMapper {

    @Select("""
            SELECT * FROM mastery WHERE user_id = #{userId} AND kp_id = #{kpId}
            """)
    Mastery selectOne(@Param("userId") Long userId, @Param("kpId") Long kpId);

    @Insert("""
            INSERT INTO mastery (user_id, kp_id, p, level, correct_count, attempt_count, last_review_at, review_stage)
            VALUES (#{userId}, #{kpId}, #{p}, #{level}, #{correctCount}, #{attemptCount}, #{lastReviewAt}, #{reviewStage})
            ON DUPLICATE KEY UPDATE
              p = VALUES(p), level = VALUES(level),
              correct_count = VALUES(correct_count), attempt_count = VALUES(attempt_count),
              last_review_at = VALUES(last_review_at), review_stage = VALUES(review_stage)
            """)
    int upsert(Mastery mastery);

    @Select("""
            SELECT m.kp_id AS kpId, kp.name AS kpName, kp.path AS path, m.p AS p, m.level AS level,
                   m.correct_count AS correctCount, m.attempt_count AS attemptCount,
                   m.last_review_at AS lastReviewAt, m.review_stage AS reviewStage
            FROM mastery m
            JOIN knowledge_point kp ON kp.id = m.kp_id
            WHERE m.user_id = #{userId} AND (kp.applicable_exams & #{mask}) > 0
            ORDER BY m.p ASC
            """)
    List<Map<String, Object>> selectByUser(@Param("userId") Long userId, @Param("mask") int mask);

    /**
     * 雷达图：按章（level=2）聚合其下考点的平均 p 值，缺失按初始 0.20 计。
     */
    @Select("""
            SELECT chapter.id AS chapterId, chapter.name AS chapterName,
                   ROUND(AVG(COALESCE(m.p, 0.20)), 4) AS p
            FROM knowledge_point chapter
            JOIN knowledge_point kp ON kp.parent_id = chapter.id AND kp.level = 3
            LEFT JOIN mastery m ON m.kp_id = kp.id AND m.user_id = #{userId}
            WHERE chapter.level = 2 AND (chapter.applicable_exams & #{mask}) > 0
              AND (kp.applicable_exams & #{mask}) > 0
            GROUP BY chapter.id, chapter.name, chapter.sort_no
            ORDER BY chapter.sort_no ASC
            """)
    List<Map<String, Object>> selectRadar(@Param("userId") Long userId, @Param("mask") int mask);

    @Select("""
            SELECT m.kp_id AS kpId, kp.name AS kpName, m.p AS p, m.level AS level,
                   m.last_review_at AS lastReviewAt
            FROM mastery m
            JOIN knowledge_point kp ON kp.id = m.kp_id
            WHERE m.user_id = #{userId} AND (kp.applicable_exams & #{mask}) > 0
            ORDER BY m.p ASC, m.attempt_count DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectWeakTop(@Param("userId") Long userId,
                                            @Param("mask") int mask,
                                            @Param("limit") int limit);

    @Select("""
            SELECT COUNT(*) FROM mastery m JOIN knowledge_point kp ON kp.id = m.kp_id
            WHERE m.user_id = #{userId} AND (kp.applicable_exams & #{mask}) > 0 AND m.p >= #{threshold}
            """)
    long countMastered(@Param("userId") Long userId, @Param("mask") int mask,
                       @Param("threshold") BigDecimal threshold);

    @Select("""
            SELECT COALESCE(AVG(m.p), 0.20) FROM mastery m JOIN knowledge_point kp ON kp.id = m.kp_id
            WHERE m.user_id = #{userId} AND (kp.applicable_exams & #{mask}) > 0
            """)
    BigDecimal selectAvgP(@Param("userId") Long userId, @Param("mask") int mask);

    @Select("""
            SELECT COUNT(*) FROM review_schedule WHERE user_id = #{userId} AND status = 'PENDING' AND due_at <= #{now}
            """)
    long countDueReview(@Param("userId") Long userId, @Param("now") LocalDateTime now);
}
