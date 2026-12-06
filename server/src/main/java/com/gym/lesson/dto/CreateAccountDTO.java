package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 创建账号（超管建分管长；分管长建学员账号；教练账号由 /coaches 创建，不走此接口）。
 */
@Data
public class CreateAccountDTO {

    /** BRANCH_ADMIN 或 STUDENT */
    @NotBlank(message = "缺少角色")
    @Pattern(regexp = "BRANCH_ADMIN|STUDENT", message = "仅支持创建分管长或学员账号")
    private String role;

    @NotBlank(message = "请输入姓名")
    private String realName;

    @NotBlank(message = "请输入登录手机号")
    @Pattern(regexp = "1\\d{10}", message = "手机号格式不正确")
    private String username;

    /** 初始密码：留空则使用默认初始密码 123456（响应中返回一次） */
    @Size(min = 0, max = 32)
    private String password;

    /** 学员账号必填：绑定的学员 ID */
    @NotNull(message = "学员账号必须指定学员")
    private Long studentId;

    private String remark;
}
