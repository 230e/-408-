package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("plan_draft")
public class PlanDraft {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long planId;
    /** trigger 是 MySQL 保留字，查询时需反引号转义 */
    @TableField("`trigger`")
    private String trigger;
    private String reason;
    private String draftJson;
    private String status;
    private LocalDateTime createdAt;
}
