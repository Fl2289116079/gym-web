package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 学员档案绑定学员端账号（分馆长操作） */
@Data
public class BindAccountDTO {

    @NotBlank(message = "请输入登录手机号")
    @Pattern(regexp = "1\\d{10}", message = "手机号格式不正确")
    private String username;
}
