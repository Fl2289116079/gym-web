package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 积分自定义快捷设置新增/编辑入参（v1.3.0） */
@Data
public class PointPresetDTO {

    @NotBlank(message = "快捷项名称不能为空")
    @Size(max = 50, message = "快捷项名称不能超过 50 个字")
    private String name;

    /** 积分变动：正数=增加，负数=扣减，不可为 0 */
    @NotNull(message = "请输入积分变动数值")
    private Integer delta;

    private Integer sort;
}
