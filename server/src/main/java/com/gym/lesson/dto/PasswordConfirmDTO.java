package com.gym.lesson.dto;

import lombok.Data;

/**
 * 危险操作的登录密码确认（v1.4.0 超管删除账号）。
 * 不加 @NotBlank：请求体缺失时由服务层给出「请输入登录密码」的中文提示，而不是校验框架的通用报错。
 */
@Data
public class PasswordConfirmDTO {

    /** 当前登录的超管登录密码 */
    private String password;
}
