package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 请假（v1.5.0）：学员对某班某天的一节课请假，那节课不自动签到；空出的名额自动补给候补的学员 */
@Data
@TableName("schedule_leave")
public class ScheduleLeave {

    public static final String STATUS_PENDING = "PENDING";
    /** 已处理：课次已按请假记档 */
    public static final String STATUS_DONE = "DONE";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    private Long classId;
    private Long studentId;
    private LocalDate lessonDate;
    private String reason;
    private String status;
    private LocalDateTime createdAt;
}
