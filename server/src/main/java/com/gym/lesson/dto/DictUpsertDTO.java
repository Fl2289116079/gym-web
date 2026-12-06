package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 字典项新增/编辑 */
@Data
public class DictUpsertDTO {

    /** PROJECT / LESSON_TYPE */
    @NotBlank(message = "缺少字典类型")
    private String dictType;

    @NotBlank(message = "字典名称不能为空")
    private String label;

    @NotNull(message = "缺少排序号")
    private Integer sort;

    /** 1 启用 0 停用（编辑用） */
    private Integer status;
}
