package com.kymath.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("import_batch")
public class ImportBatch {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String fileName;
    private Long operatorId;
    private Integer total;
    private Integer success;
    private Integer failed;
    private String status;
    private String errorLog;
    private LocalDateTime createdAt;
}
