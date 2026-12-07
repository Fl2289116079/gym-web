package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 排课学员（一节课的多名上课学员；schedule_id + student_id 唯一） */
@Data
@TableName("course_schedule_student")
public class CourseScheduleStudent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long scheduleId;
    private Long studentId;
}
