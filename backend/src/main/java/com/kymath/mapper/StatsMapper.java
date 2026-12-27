package com.kymath.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 真题考点热力图聚合查询（API §3.13）：按 examType 单独聚合，不跨科类混算。
 */
@Mapper
public interface StatsMapper {

    @Select("""
            SELECT DISTINCT year FROM question
            WHERE exam_type = #{examType} AND year IS NOT NULL
              AND (#{yearFrom} IS NULL OR year >= #{yearFrom})
              AND (#{yearTo} IS NULL OR year <= #{yearTo})
            ORDER BY year ASC
            """)
    List<Integer> selectYears(@Param("examType") String examType,
                              @Param("yearFrom") Integer yearFrom,
                              @Param("yearTo") Integer yearTo);

    /**
     * 年份 × 考点聚合：分值取 question.score（卷面真值）按 question_kp.weight 分摊；
     * score 为空的题按题型默认分值估算（选择/填空 5 分、解答 10 分）并记估算题数。
     */
    @Select("""
            SELECT q.year AS year, qk.kp_id AS kpId,
                   COUNT(DISTINCT q.id) AS cnt,
                   ROUND(SUM(COALESCE(q.score, CASE WHEN q.q_type = 3 THEN 10 ELSE 5 END) * qk.weight), 1) AS score,
                   SUM(CASE WHEN q.score IS NULL THEN 1 ELSE 0 END) AS estCnt,
                   GROUP_CONCAT(DISTINCT q.id ORDER BY q.id SEPARATOR ',') AS qids
            FROM question q
            JOIN question_kp qk ON qk.question_id = q.id
            JOIN knowledge_point k ON k.id = qk.kp_id
                 AND k.level = #{kpLevel} AND (k.applicable_exams & #{mask}) > 0
            WHERE q.exam_type = #{examType}
              AND q.year IS NOT NULL
              AND (#{yearFrom} IS NULL OR q.year >= #{yearFrom})
              AND (#{yearTo} IS NULL OR q.year <= #{yearTo})
            GROUP BY q.year, qk.kp_id
            ORDER BY q.year ASC, qk.kp_id ASC
            """)
    List<Map<String, Object>> selectCells(@Param("examType") String examType,
                                          @Param("kpLevel") int kpLevel,
                                          @Param("mask") int mask,
                                          @Param("yearFrom") Integer yearFrom,
                                          @Param("yearTo") Integer yearTo);
}
