package com.gym.lesson.common;

import lombok.Getter;

/**
 * 业务异常：msg 面向用户可直接展示（中文）。code 遵循统一错误码约定。
 */
@Getter
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(int code, String msg) {
        super(msg);
        this.code = code;
    }

    /** 400 业务错误 */
    public static BusinessException bad(String msg) {
        return new BusinessException(400, msg);
    }

    /** 403 越权/无权限 */
    public static BusinessException forbidden(String msg) {
        return new BusinessException(403, msg);
    }

    /** 404 资源不存在（越权场景统一按 403 处理，不暴露资源是否存在） */
    public static BusinessException notFound(String msg) {
        return new BusinessException(404, msg);
    }
}
