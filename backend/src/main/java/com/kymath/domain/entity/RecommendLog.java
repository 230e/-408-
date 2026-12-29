package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("recommend_log")
public class RecommendLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long sessionId;
    private String action;
    private Long kpId;
    private String ruleCode;
    private String reasonJson;
    private String citations;
    private Integer adopted;
    private LocalDateTime createdAt;
}
