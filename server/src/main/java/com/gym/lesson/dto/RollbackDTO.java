package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 超管数据回档入参（v1.3.0）：须输入超级管理员密码确认 */
@Data
public class RollbackDTO {

    @NotBlank(message = "请输入超级管理员密码以确认回档")
    private String password;
}
