package com.gym.lesson.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 手工增加积分（PRD 4.13 规则 3：只增不减，数量为正整数，备注选填） */
@Data
public class PointAddDTO {

    @NotNull(message = "请输入增加的积分数量")
    @Min(value = 1, message = "增加的积分数量必须大于 0")
    @Max(value = 100000, message = "单次增加的积分数量不能超过 100000")
    private Integer points;

    @Size(max = 100, message = "备注不能超过 100 字")
    private String remark;
}
