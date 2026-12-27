package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("question_list_item")
public class QuestionListItem {
    private Long listId;
    private Long questionId;
    private Integer sortNo;
    private LocalDateTime addedAt;
}
