package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("mock_exam_item")
public class MockExamItem {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long mockId;
    private Long questionId;
    private Integer qNo;
    private String answerSnapshot;
    private String stepResults;
    private Integer correct;
    private Integer selfRating;
    private Integer costMs;
    private LocalDateTime updatedAt;
}
