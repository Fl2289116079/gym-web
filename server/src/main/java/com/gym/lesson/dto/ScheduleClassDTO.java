package com.gym.lesson.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 新增排课（v1.5.0，V5.0 需求文档）：一个班 = 教练 + 周几 + 上课时间 + 课程类型，每周循环上课。
 * 学员选填（也可以之后在新增学员时选班）。教练只能给自己排课，coachId 忽略、取登录态。
 * 编辑时只传要改的字段；capacity 传 0 表示不限人数，不传表示不改。
 */
@Data
public class ScheduleClassDTO {

    /** 上课教练（教练本人调用时忽略，固定为本人） */
    private Long coachId;

    @NotBlank(message = "请选择课程类型")
    private String project;

    /** 周几：1=周一 … 7=周日 */
    @NotNull(message = "请选择周几")
    @Min(value = 1, message = "周几须为 1–7")
    @Max(value = 7, message = "周几须为 1–7")
    private Integer weekday;

    /** 开始时间 HH:mm */
    @NotBlank(message = "请选择上课时间")
    private String startTime;

    /** 结束时间 HH:mm，须晚于开始时间 */
    @NotBlank(message = "请选择下课时间")
    private String endTime;

    /** 最高人数：空=不限；0=不限；须不小于 1。班级满员后学员端只能候补 */
    @Min(value = 0, message = "最高人数不能为负数")
    private Integer capacity;

    /** 固定学员（选填） */
    private List<Long> studentIds;

    /** 编辑用：1 启用 0 停用 */
    private Integer status;
}
