package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 教练新增/编辑（创建教练自动开通教练账号） */
@Data
public class CoachUpsertDTO {

    @NotBlank(message = "教练姓名不能为空")
    private String name;

    @NotBlank(message = "教练联系电话不能为空")
    private String phone;

    /**
     * 初始密码：仅新建时生效，留空取全馆统一默认值（PRD 3.3 规则 2）。
     * v1.2.0 之前后端不接收该字段，表单里改过的密码并不生效（QA D-7）。
     */
    @Size(min = 6, max = 32, message = "初始密码长度须为 6–32 位")
    private String initialPassword;

    private String remark;

    /** 所属分馆（v1.5.0，仅超管新建时可指定）；不传取操作人的分馆 */
    private Long branchId;
}
