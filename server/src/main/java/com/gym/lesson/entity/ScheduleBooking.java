package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 约课 / 候补（v1.5.0）：学员临时调到课表里的其它班级，只改当次课。
 * fromClassId 是被调换的原班级——那一周原班级的课不自动签到；下一次仍按原时间，除非管理侧改学员的班级。
 */
@Data
@TableName("schedule_booking")
public class ScheduleBooking {

    public static final String TYPE_BOOKING = "BOOKING";
    public static final String TYPE_WAITLIST = "WAITLIST";

    /** 已约上 */
    public static final String STATUS_BOOKED = "BOOKED";
    /** 候补中（班级已满） */
    public static final String STATUS_WAITING = "WAITING";
    /** 已上课（课次已处理） */
    public static final String STATUS_DONE = "DONE";
    /** 已取消（学员取消或请假） */
    public static final String STATUS_CANCELLED = "CANCELLED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    private Long studentId;
    /** 要去的班级 */
    private Long toClassId;
    /** 被调换的原班级；可空（纯加课） */
    private Long fromClassId;
    private LocalDate lessonDate;
    /** BOOKING / WAITLIST */
    private String type;
    /** BOOKED / WAITING / DONE / CANCELLED */
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
