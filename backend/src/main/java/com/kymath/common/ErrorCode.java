package com.kymath.common;

import org.springframework.http.HttpStatus;

/**
 * 业务错误码，契约见 docs/02-API文档.md §2.4。
 */
public enum ErrorCode {

    SUCCESS(0, HttpStatus.OK, "ok"),

    PARAM_INVALID(1001, HttpStatus.BAD_REQUEST, "参数校验失败"),
    NOT_FOUND(1002, HttpStatus.NOT_FOUND, "资源不存在"),
    STATE_CONFLICT(1003, HttpStatus.CONFLICT, "状态冲突 / 幂等键重复"),
    RATE_LIMITED(1004, HttpStatus.TOO_MANY_REQUESTS, "触发限流"),
    EXPORT_TOO_FREQUENT(1005, HttpStatus.TOO_MANY_REQUESTS, "导出过于频繁（日限 5 次）"),
    EXPORT_UNSUPPORTED(1006, HttpStatus.BAD_REQUEST, "导出格式 / kind 不支持"),
    INTERNAL_ERROR(1500, HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误"),

    UNAUTHENTICATED(2001, HttpStatus.UNAUTHORIZED, "未登录 / token 缺失"),
    TOKEN_INVALID(2002, HttpStatus.UNAUTHORIZED, "token 过期或无效"),
    TOKEN_DENIED(2003, HttpStatus.UNAUTHORIZED, "已在登出黑名单"),
    FORBIDDEN_ROLE(2004, HttpStatus.FORBIDDEN, "角色不足"),
    FORBIDDEN_RESOURCE(2005, HttpStatus.FORBIDDEN, "资源越权"),
    CAPTCHA_INVALID(2011, HttpStatus.BAD_REQUEST, "验证码错误 / 过期"),
    CAPTCHA_TOO_FREQUENT(2012, HttpStatus.TOO_MANY_REQUESTS, "验证码发送过频"),
    CAPTCHA_LOCKED(2013, HttpStatus.LOCKED, "连续错误锁定"),
    MAIL_SEND_FAILED(2014, HttpStatus.SERVICE_UNAVAILABLE, "邮件通道发送失败（60s 后可重发）"),

    QUESTION_NOT_FOUND(3001, HttpStatus.NOT_FOUND, "题目不存在"),
    KP_NOT_IN_EXAM(3002, HttpStatus.BAD_REQUEST, "该考点不属于当前 examType 大纲"),
    SOURCE_CODE_DUPLICATED(3003, HttpStatus.CONFLICT, "sourceCode 重复（导入去重）"),
    LIST_NOT_FOUND(3004, HttpStatus.NOT_FOUND, "题单不存在或越权访问"),
    LIST_ITEM_LIMIT(3005, HttpStatus.CONFLICT, "题单条目超上限"),
    ANSWER_VERSION_CONFLICT(3006, HttpStatus.CONFLICT, "答案更正版本冲突"),
    IMPORT_INVALID(3007, HttpStatus.UNPROCESSABLE_ENTITY, "题源源格式校验未通过 / 必补项缺失"),

    STEP_INVALID(4001, HttpStatus.BAD_REQUEST, "stepResults 结构非法 / seq 越界"),
    KEY_EXPR_INVALID(4002, HttpStatus.BAD_REQUEST, "关键结论 LaTeX 解析失败"),
    IDEMPOTENT_CONFLICT(4003, HttpStatus.CONFLICT, "重复提交（幂等键命中但内容不一致）"),
    MOCK_TIMEOUT(4004, HttpStatus.CONFLICT, "模考超过服务端限时"),
    MOCK_NOT_FOUND(4005, HttpStatus.NOT_FOUND, "模考场次不存在 / 未开始"),
    MOCK_STATE_INVALID(4006, HttpStatus.CONFLICT, "模考状态非法"),
    MOCK_ANSWER_BLOCKED(4007, HttpStatus.FORBIDDEN, "模考进行中不允许获取答案 / 解析"),

    PLAN_DRAFT_INVALID(5002, HttpStatus.BAD_REQUEST, "草案不存在或已确认"),
    AI_REFUSED(6001, HttpStatus.OK, "分级拒答（相似度低于阈值）"),
    AI_QUOTA_EXHAUSTED(6002, HttpStatus.TOO_MANY_REQUESTS, "AI 日配额耗尽"),
    AI_UNAVAILABLE(6003, HttpStatus.SERVICE_UNAVAILABLE, "AI 服务不可用"),
    AI_CITATION_INVALID(6005, HttpStatus.UNPROCESSABLE_ENTITY, "导出引用校验未通过");

    private final int code;
    private final HttpStatus httpStatus;
    private final String message;

    ErrorCode(int code, HttpStatus httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getMessage() {
        return message;
    }
}
