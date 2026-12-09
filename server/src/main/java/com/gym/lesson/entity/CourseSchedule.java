package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 排课（PRD 4.14 FR-16）：某教练某天的一节课，课程类型取学习项目字典 */
@Data
@TableName("course_schedule")
public class CourseSchedule {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    /** 上课教练 */
    private Long coachId;
    /** 课程类型（字典 PROJECT） */
    private String project;
    private LocalDate lessonDate;
    private LocalTime startTime;
    /** 结束时间（可空） */
    private LocalTime endTime;
    /** 排课操作账号 */
    private Long operatorId;
    private LocalDateTime createdAt;
}
