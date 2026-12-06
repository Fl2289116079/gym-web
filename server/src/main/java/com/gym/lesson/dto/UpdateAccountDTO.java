package com.gym.lesson.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 更新账号（状态/姓名/手机号） */
@Data
public class UpdateAccountDTO {

    /** 1 启用 0 停用；为空表示不改状态 */
    private Integer status;

    private String realName;

    @Pattern(regexp = "^$|1\\d{10}", message = "手机号格式不正确")
    private String username;

    /** 是否同步更新学员档案的联系电话（学员账号） */
    @NotNull(message = "缺少 syncPhone 标记")
    private Boolean syncPhone;
}
