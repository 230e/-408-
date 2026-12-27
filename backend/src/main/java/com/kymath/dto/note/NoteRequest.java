package com.kymath.dto.note;

import lombok.Data;

@Data
public class NoteRequest {

    private String title;
    private Long kpId;
    /** 手写补充 / 正文，写入 content JSON 的 personal 字段；结构化字段（theorems/steps 等）保留不动 */
    private String personal;
}
