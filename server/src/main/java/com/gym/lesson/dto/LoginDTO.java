package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 登录请求 */
@Data
public class LoginDTO {

    @NotBlank(message = "请输入手机号")
    private String username;

    @NotBlank(message = "请输入密码")
    private String password;
}
