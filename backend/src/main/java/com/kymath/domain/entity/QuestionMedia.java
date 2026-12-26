package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("question_media")
public class QuestionMedia {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long questionId;
    private String mediaType;
    private String url;
    private String title;
    private String sourceNote;
}
