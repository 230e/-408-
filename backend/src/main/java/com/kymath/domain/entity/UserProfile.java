package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("user_profile")
public class UserProfile {

    @TableId(type = IdType.INPUT)
    private Long userId;
    private String examType;
    private Integer targetScore;
    private LocalDate examDate;
    private Integer dailyMinutes;
    private Integer dailyQuestions;
    private Integer diagnoseDone;
    private String currentStage;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
