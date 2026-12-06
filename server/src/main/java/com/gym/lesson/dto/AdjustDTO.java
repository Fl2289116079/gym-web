package com.gym.lesson.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 课时调整（PRD 4.6：原因必填、禁负数） */
@Data
public class AdjustDTO {

    @NotNull(message = "请输入调整课时数")
    @Min(value = -9999, message = "调整量超出范围")
    @Max(value = 9999, message = "调整量超出范围")
    private Integer delta;

    @NotBlank(message = "调整原因不能为空")
    private String reason;
}
