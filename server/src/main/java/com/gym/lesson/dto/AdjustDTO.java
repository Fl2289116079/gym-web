package com.gym.lesson.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 课时调整（PRD 4.6：原因必填、禁负数）。v1.9.0 起支持 0.5 步进（教练单次上限 +1 不变） */
@Data
public class AdjustDTO {

    @NotNull(message = "请输入调整课时数")
    @DecimalMin(value = "-9999", message = "调整量超出范围")
    @DecimalMax(value = "9999", message = "调整量超出范围")
    @Digits(integer = 4, fraction = 1, message = "调整量最多一位小数")
    private BigDecimal delta;

    @NotBlank(message = "调整原因不能为空")
    private String reason;
}
