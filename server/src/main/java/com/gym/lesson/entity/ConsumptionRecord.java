package com.gym.lesson.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消课记录（一次签到一条）。lesson_count 为该次签到扣减的课时数（v1.2.0 起支持一人一次消多节；
 * 不限次学员签到只记出勤，本列为 0）。「消课人次」按行数计，「消课总课时」按 lesson_count 求和。
 */
@Data
@TableName("consumption_record")
public class ConsumptionRecord {

    /** 批量消课 */
    public static final String SOURCE_BATCH = "BATCH";
    /** 历史导入 */
    public static final String SOURCE_IMPORT = "IMPORT";
    /** 下课后自动签到（v1.5.0：按课表自动消课，没有操作人） */
    public static final String SOURCE_AUTO = "AUTO";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    /** 所属分馆（v1.5.0，随学员）：数据层按分馆隔离 */
    private Long branchId;
    /** 任课教练（批量消课时为发起教练；自动签到时为班级的教练，可为空） */
    private Long coachId;
    /** 消课前课时快照（不限次学员为 0） */
    private BigDecimal beforeCount;
    /** 消课后课时快照（不限次学员为 0） */
    private BigDecimal afterCount;
    /** 本次消课数（该次签到扣减的课时；不限次学员为 0） */
    private BigDecimal lessonCount;
    private String lessonType;
    private String project;
    /** 操作账号（批量消课） */
    private Long operatorId;
    /** BATCH 批量 / SCAN 扫码 / IMPORT 导入 */
    private String source;
    /** 课堂签到会话 ID（扫码来源） */
    private Long sessionId;
    /** 自动签到对应的课次（schedule_lesson.id，v1.5.0）；手工消课为空 */
    private Long scheduleLessonId;
    private LocalDateTime consumeTime;
}
