package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 新增排课（PRD 4.14 FR-16）。教练只能给自己排课（coachId 忽略，取登录态），
 * 分馆长/超管须指定 coachId。repeatUntil 选填：每周同一时间重复，直到该日期（含）。
 */
@Data
public class ScheduleUpsertDTO {

    @NotNull(message = "请选择上课日期")
    private LocalDate date;

    /** 开始时间 HH:mm */
    @NotBlank(message = "请选择开始时间")
    private String startTime;

    /** 结束时间 HH:mm（选填） */
    private String endTime;

    @NotBlank(message = "请选择课程类型")
    private String project;

    /** 上课教练（教练本人调用时忽略，固定为本人） */
    private Long coachId;

    @NotEmpty(message = "请选择上课学员")
    private List<Long> studentIds;

    /** 每周重复至该日期（选填；须晚于上课日期） */
    private LocalDate repeatUntil;
}
