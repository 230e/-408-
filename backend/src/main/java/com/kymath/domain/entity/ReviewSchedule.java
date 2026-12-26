package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("review_schedule")
public class ReviewSchedule {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long kpId;
    private Long questionId;
    private LocalDateTime dueAt;
    private Integer stage;
    private String status;
}
