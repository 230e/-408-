package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 联合主键 (user_id, kp_id)，使用自定义 SQL 维护，不套 MyBatis-Plus 单主键约定。
 */
@Data
@TableName("mastery")
public class Mastery {

    private Long userId;
    private Long kpId;
    private BigDecimal p;
    private Integer level;
    private Integer correctCount;
    private Integer attemptCount;
    private LocalDateTime lastReviewAt;
    private Integer reviewStage;
    private LocalDateTime updatedAt;
}
