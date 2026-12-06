package com.gym.lesson.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 学员新增/编辑表单（必填项与 PRD 4.3 字段表一致） */
@Data
public class StudentUpsertDTO {

    @NotBlank(message = "姓名不能为空")
    private String name;

    /** 出生年月（选填）：页面已不录入（PRD V1.2 / 4.3 注）；编辑时不传则保留库内原值 */
    private LocalDate birthDate;

    @NotBlank(message = "家长联系方式不能为空")
    private String parentPhone;

    /** 学员端登录手机号（留空则不开通学员端） */
    private String accountPhone;

    @NotBlank(message = "学习项目不能为空")
    private String project;

    @NotNull(message = "课时数量不能为空")
    @Min(value = 0, message = "课时数量不能为负数")
    private Integer lessonCount;

    @NotNull(message = "报名价格不能为空")
    @DecimalMin(value = "0", message = "报名价格不能为负数")
    private BigDecimal registrationPrice;

    @NotNull(message = "到期时间不能为空")
    private LocalDate expireDate;

    @NotBlank(message = "课时类型不能为空")
    private String lessonType;

    /** 所属教练（可为空=未分配） */
    private Long coachId;

    private String remark;
}
