package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 重置指定账号密码（分管长/超管） */
@Data
public class ResetPasswordDTO {

    @NotNull(message = "缺少目标账号 ID")
    private Long targetUserId;

    @NotBlank(message = "请输入新密码")
    @Size(min = 6, max = 32, message = "新密码长度至少 6 位")
    private String newPassword;
}
