package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 重置指定账号密码（分馆长/超管）。目标账号以路径参数为准，targetUserId 可不传（传了须与路径一致）。
 * 长度下限放到 3 位是为了容纳学员账号的统一密码 123，其余角色仍须 ≥6 位（服务层按目标账号角色校验）。
 */
@Data
public class ResetPasswordDTO {

    private Long targetUserId;

    @NotBlank(message = "请输入新密码")
    @Size(min = 3, max = 32, message = "新密码长度应在 3–32 位")
    private String newPassword;
}
