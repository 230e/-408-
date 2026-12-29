package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("export_task")
public class ExportTask {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String kind;
    private String params;
    private String status;
    private String filePath;
    private Integer fileSize;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
}
