package com.gym.lesson.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 手工调整积分（增加与扣减共用，PRD 4.13 规则 3）：数量为正整数（1–100000），备注选填。
 * 增减方向由接口决定（/points/add 增加、/points/deduct 扣减），数量本身不带正负号。
 */
@Data
public class PointAddDTO {

    @NotNull(message = "请输入积分数量")
    @Min(value = 1, message = "积分数量必须大于 0")
    @Max(value = 100000, message = "单次调整的积分数量不能超过 100000")
    private Integer points;

    @Size(max = 100, message = "备注不能超过 100 字")
    private String remark;
}
