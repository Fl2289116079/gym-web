package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 课次（v1.5.0）：某班某天的一节课。下课后由定时任务生成并自动签到；
 * (class_id, lesson_date) 唯一索引保证同一节课只处理一次（含服务重启后的补跑）。
 */
@Data
@TableName("schedule_lesson")
public class ScheduleLesson {

    /** 待处理 */
    public static final String STATUS_PENDING = "PENDING";
    /** 已处理（逐人签到结果已写入 schedule_lesson_student） */
    public static final String STATUS_DONE = "DONE";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    private Long classId;
    private LocalDate lessonDate;
    /** 开始时间（课次快照：班级之后改时间不影响已上的课） */
    private LocalTime startTime;
    private LocalTime endTime;
    private String status;
    private LocalDateTime processedAt;
    private LocalDateTime createdAt;
}
