package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 创建分馆长账号（仅超管，PRD 3.2 权限矩阵）。
 * 教练账号在「教练管理」创建，学员账号在新增学员时自动开通（账号=姓名），都不走此接口；
 * v1.2.0 起本接口只建分馆长，密码字段名与前端一致（initialPassword 由前端映射为 password）。
 */
@Data
public class CreateAccountDTO {

    @NotBlank(message = "请输入姓名")
    private String realName;

    /** 分馆长的登录账号仍为手机号（教练与分馆长账号保留手机号 + 6 位以上密码） */
    @NotBlank(message = "请输入登录手机号")
    @Pattern(regexp = "1\\d{10}", message = "手机号格式不正确")
    private String username;

    /** 初始密码：留空则使用默认初始密码 123456（响应中返回一次） */
    @Size(max = 32, message = "初始密码不能超过 32 位")
    private String password;

    /** 所属分馆（v1.5.0）：这个分馆长管理哪个分馆，登录后只看该分馆的数据；不传取超管的分馆 */
    private Long branchId;
}
