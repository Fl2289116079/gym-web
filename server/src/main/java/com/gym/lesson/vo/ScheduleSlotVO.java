package com.gym.lesson.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

/** 某日期段内「排课 × 上课学员」的一行（v1.4.0 消课记录导出匹配开课/截止时间用，非接口输出） */
@Data
public class ScheduleSlotVO {

    private Long scheduleId;
    private Long studentId;
    private LocalDate lessonDate;
    private LocalTime startTime;
    private LocalTime endTime;
}
