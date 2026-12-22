package com.gym.lesson.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/** 设置学员的固定班级（v1.5.0）：整组覆盖，传空数组表示不在任何班级 */
@Data
public class StudentClassesDTO {

    @NotNull(message = "请提交班级列表")
    private List<Long> classIds;
}
