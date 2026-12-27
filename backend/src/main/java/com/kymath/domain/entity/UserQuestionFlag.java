package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("user_question_flag")
public class UserQuestionFlag {
    private Long userId;
    private Long questionId;
    private String flagType;
    private String note;
    private LocalDateTime createdAt;
}
