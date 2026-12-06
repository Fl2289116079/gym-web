package com.gym.lesson.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/** 学员批量指派教练 */
@Data
public class AssignCoachDTO {

    @NotEmpty(message = "未选择任何学员")
    private List<Long> studentIds;

    @NotNull(message = "请选择教练")
    private Long coachId;
}
