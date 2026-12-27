package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("note_export")
public class NoteExport {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long sessionId;
    private Long kpId;
    private String exportType;
    private String title;
    private String content;
    private String citations;
    private Long cardId;
    private Integer indexed;
    private LocalDateTime createdAt;
}
