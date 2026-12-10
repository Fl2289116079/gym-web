package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 班级（v1.5.0，V5.0 需求文档）：每周固定时间上课的一个班，是排课、课表与自动签到的基本单位。
 * 学员报课（加入班级）即开始上课，课时消耗完后自动签到会失败并提醒教练，所以班级不设结束日期。
 */
@Data
@TableName("schedule_class")
public class ScheduleClass {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    /** 上课教练 */
    private Long coachId;
    /** 课程类型（字典 PROJECT） */
    private String project;
    /** 周几：1=周一 … 7=周日 */
    private Integer weekday;
    private LocalTime startTime;
    private LocalTime endTime;
    /** 最高人数；空=不限人数 */
    private Integer capacity;
    /** 1 启用 0 停用 */
    private Integer status;
    /** 生效日期（含）：从这天起每周上课，之前的日子不补课次 */
    private LocalDate validFrom;
    /** 停用日期（含）：停用后不再产生新的课次 */
    private LocalDate validUntil;
    private String remark;
    /** 排课操作账号 */
    private Long operatorId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
