package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 课次的逐人签到结果（v1.5.0）：谁上了这节课、谁请假、谁没签上及原因 */
@Data
@TableName("schedule_lesson_student")
public class ScheduleLessonStudent {

    /** 固定班级的学员 */
    public static final String SOURCE_FIXED = "FIXED";
    /** 约课来的学员 */
    public static final String SOURCE_BOOKED = "BOOKED";
    /** 候补补进的学员 */
    public static final String SOURCE_WAITLIST = "WAITLIST";

    /** 已自动签到 */
    public static final String STATUS_SIGNED = "SIGNED";
    /** 请假，不扣课时 */
    public static final String STATUS_LEAVE = "LEAVE";
    /** 没签到（课时不足、这一周约课调去了别的班、已归档等），原因见 message */
    public static final String STATUS_SKIPPED = "SKIPPED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    private Long lessonId;
    private Long classId;
    private Long studentId;
    private LocalDate lessonDate;
    /** FIXED / BOOKED / WAITLIST */
    private String source;
    /** SIGNED / LEAVE / SKIPPED */
    private String status;
    /** SIGNED 时对应的消课记录 */
    private Long consumptionId;
    private String message;
    private LocalDateTime createdAt;
}
