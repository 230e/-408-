package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("plan_task")
public class PlanTask {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    private Long userId;
    private LocalDate taskDate;
    private String taskType;
    private Long kpId;
    private String questionIds;
    private Integer estMinutes;
    private String why;
    private String status;
    private LocalDateTime finishAt;
}
