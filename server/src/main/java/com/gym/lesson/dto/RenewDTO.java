package com.gym.lesson.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 续费登记（PRD 4.5） */
@Data
public class RenewDTO {

    @NotNull(message = "请输入续费价格")
    @DecimalMin(value = "0", message = "续费价格不能为负数")
    private BigDecimal price;

    @NotNull(message = "请输入续费课时数")
    @Min(value = 1, message = "续费课时数至少为 1")
    private Integer lessonCount;

    /** 新到期时间：留空表示只加课时、不延长有效期 */
    private LocalDate expireDate;

    private String remark;
}
