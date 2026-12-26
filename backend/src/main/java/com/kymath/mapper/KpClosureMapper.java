package com.kymath.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface KpClosureMapper {

    /**
     * 沿闭包表上溯祖先（不含自身），用于 v1.1 前置依赖补漏。
     */
    @Select("""
            SELECT kp.id AS kpId, kp.name AS name, kp.path AS path, kp.level AS level,
                   kc.depth AS depth, kp.exam_frequency AS examFrequency
            FROM kp_closure kc
            JOIN knowledge_point kp ON kp.id = kc.ancestor
            WHERE kc.descendant = #{kpId} AND kc.depth > 0 AND kc.depth <= #{maxDepth}
            ORDER BY kc.depth ASC
            """)
    List<Map<String, Object>> selectAncestors(@Param("kpId") Long kpId, @Param("maxDepth") int maxDepth);

    @Select("""
            SELECT kc.descendant AS kpId
            FROM kp_closure kc
            WHERE kc.ancestor = #{kpId}
            """)
    List<Long> selectSubtreeIds(@Param("kpId") Long kpId);
}
