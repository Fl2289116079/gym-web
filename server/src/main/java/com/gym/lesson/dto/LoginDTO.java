package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 登录请求。登录名为「账号」：教练/分馆长/超管用手机号，学员用姓名（PRD 3.3 规则 1） */
@Data
public class LoginDTO {

    @NotBlank(message = "请输入账号")
    @Size(max = 50, message = "账号长度不能超过 50 位")
    private String username;

    @NotBlank(message = "请输入密码")
    private String password;
}
