package com.kymath.mapper;

import com.kymath.domain.entity.QuestionListItem;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface QuestionListItemMapper {

    @Select("""
            SELECT list_id, question_id, sort_no, added_at FROM question_list_item
            WHERE list_id = #{listId}
            ORDER BY added_at ASC, question_id ASC
            """)
    List<QuestionListItem> selectByList(@Param("listId") Long listId);

    @Select("SELECT COUNT(*) FROM question_list_item WHERE list_id = #{listId}")
    long countByList(@Param("listId") Long listId);

    @Insert("""
            INSERT IGNORE INTO question_list_item (list_id, question_id, sort_no)
            VALUES (#{listId}, #{questionId}, #{sortNo})
            """)
    int insertItem(@Param("listId") Long listId, @Param("questionId") Long questionId, @Param("sortNo") int sortNo);

    @Delete("DELETE FROM question_list_item WHERE list_id = #{listId} AND question_id = #{questionId}")
    int deleteItem(@Param("listId") Long listId, @Param("questionId") Long questionId);

    @Delete("DELETE FROM question_list_item WHERE list_id = #{listId}")
    int deleteByList(@Param("listId") Long listId);
}
