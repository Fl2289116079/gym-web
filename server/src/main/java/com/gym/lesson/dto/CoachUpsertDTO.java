package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 教练新增/编辑（创建教练自动开通教练账号） */
@Data
public class CoachUpsertDTO {

    @NotBlank(message = "教练姓名不能为空")
    private String name;

    @NotBlank(message = "教练联系电话不能为空")
    private String phone;

    private String remark;
}
