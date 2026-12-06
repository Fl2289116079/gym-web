package com.gym.lesson.common;

import lombok.Data;

/**
 * 统一响应体（PRD 6.4）：
 * code=0 成功；401 未登录/会话过期；403 无权限（越权）；4xx 业务错误；500 系统异常。
 */
@Data
public class Result<T> {

    private Integer code;
    private String msg;
    private T data;

    public static <T> Result<T> ok() {
        return ok(null);
    }

    public static <T> Result<T> ok(T data) {
        Result<T> r = new Result<>();
        r.code = 0;
        r.msg = "ok";
        r.data = data;
        return r;
    }

    public static <T> Result<T> error(int code, String msg) {
        Result<T> r = new Result<>();
        r.code = code;
        r.msg = msg;
        return r;
    }

    public static <T> Result<T> bad(String msg) {
        return error(400, msg);
    }

    public static <T> Result<T> forbidden(String msg) {
        return error(403, msg);
    }
}
