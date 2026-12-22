package com.gym.lesson.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 续费登记（PRD 4.5）。课时数按卡类型在服务层校验：
 * 普通课时卡 ≥1；不限次卡续费只延长有效期，课时数忽略（不填即可）。
 */
@Data
public class RenewDTO {

    @NotNull(message = "请输入续费价格")
    @DecimalMin(value = "0", message = "续费价格不能为负数")
    private BigDecimal price;

    @DecimalMin(value = "0.5", message = "续费课时数至少为 0.5")
    @Digits(integer = 4, fraction = 1, message = "续费课时数最多一位小数")
    private BigDecimal lessonCount;

    /** 目标卡类型（v1.3.0）：true=不限次 false=限次；不传时保持学员原卡类型 */
    private Boolean unlimited;

    /** 新到期时间：普通学员留空表示只加课时；不限次学员续费必填 */
    private LocalDate expireDate;

    private String remark;
}
