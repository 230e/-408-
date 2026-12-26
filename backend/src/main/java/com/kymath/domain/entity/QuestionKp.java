package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("question_kp")
public class QuestionKp {

    private Long questionId;
    private Long kpId;
    private BigDecimal weight;
}
