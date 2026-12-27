package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("mock_exam")
public class MockExam {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long paperId;
    private String examType;
    private LocalDateTime startedAt;
    private Integer durationSec;
    private LocalDateTime submittedAt;
    private String status;
    private BigDecimal objectiveScore;
    private BigDecimal subjectiveRate;
    private String timeDist;
    private LocalDateTime createdAt;
}
