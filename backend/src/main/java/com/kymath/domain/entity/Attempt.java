package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("attempt")
public class Attempt {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long questionId;
    private Integer correct;
    private Integer costMs;
    private String wrongType;
    private Integer selfRating;
    private String answerSnapshot;
    private String stepResults;
    private BigDecimal stepPassRate;
    private Integer stuckStepNo;
    private String nextAction;
    private LocalDateTime createdAt;
}
