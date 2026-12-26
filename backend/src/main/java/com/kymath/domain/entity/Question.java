package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("question")
public class Question {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String sourceCode;
    private String examType;
    private Long paperId;
    private Integer year;
    private Integer qNo;
    private Integer qType;
    private BigDecimal score;
    private String stem;
    private String answer;
    private String analysis;
    private String tags;
    private BigDecimal difficulty;
    private String imgUrl;
    private Long batchId;
    private Integer answerVersion;
    private String correctionNote;
    private LocalDateTime correctedAt;
    private LocalDateTime createdAt;
}
