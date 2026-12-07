package com.gym.lesson.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 学员新增/编辑表单（必填项与 PRD 4.3 字段表一致）。
 * v1.2.0：所属教练必填；新增「不限次卡」——勾选后不填课时数量，签到只记出勤；
 * 学员账号不再手工录入，新增学员时自动开通（账号=姓名，初始密码 123）。
 */
@Data
public class StudentUpsertDTO {

    @NotBlank(message = "姓名不能为空")
    private String name;

    /** 出生年月（选填）：页面已不录入（PRD V1.2 / 4.3 注）；编辑时不传则保留库内原值 */
    private LocalDate birthDate;

    @NotBlank(message = "家长联系方式不能为空")
    private String parentPhone;

    @NotBlank(message = "学习项目不能为空")
    private String project;

    /** 课时数量：普通课时卡必填（≥0）；不限次卡忽略（服务层按卡类型校验） */
    @Min(value = 0, message = "课时数量不能为负数")
    private Integer lessonCount;

    /** 是否不限次卡（半年卡）：缺省 false */
    private Boolean unlimited;

    @NotNull(message = "报名价格不能为空")
    @DecimalMin(value = "0", message = "报名价格不能为负数")
    private BigDecimal registrationPrice;

    @NotNull(message = "到期时间不能为空")
    private LocalDate expireDate;

    @NotBlank(message = "课时类型不能为空")
    private String lessonType;

    /**
     * 所属教练（必填；服务层按最终生效的教练校验是否存在且在职）。
     * 教练本人新增学员时不传——服务端固定为本人，所以这里不加 @NotNull。
     */
    private Long coachId;

    private String remark;

    public boolean hasUnlimitedCard() {
        return Boolean.TRUE.equals(unlimited);
    }
}
