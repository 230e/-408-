package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("knowledge_point")
public class KnowledgePoint {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String subject;
    private Long parentId;
    private String path;
    private Integer level;
    private String name;
    private Integer applicableExams;
    private BigDecimal examFrequency;
    private BigDecimal difficultyAvg;
    private String summary;
    private String matchKeywords;
    private Integer sortNo;
}
