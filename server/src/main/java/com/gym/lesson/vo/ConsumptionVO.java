package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

/**
 * 消课记录行（联表结果）。时间字段在 SQL 层返回 datetime，经全局 Jackson 配置输出
 * yyyy-MM-dd HH:mm:ss。
 */
@Data
public class ConsumptionVO {

    private Long id;
    private Long studentId;
    private String studentName;
    private Long coachId;
    private String coachName;
    /** 消课前课时快照（不限次学员为 0，前端不展示） */
    private BigDecimal beforeCount;
    /** 消课后课时快照（不限次学员为 0，前端不展示） */
    private BigDecimal afterCount;
    /** 本次消课数：一次签到扣了几节课；不限次学员为 0 */
    private BigDecimal lessonCount;
    /** 该学员是否不限次卡（取学员当前档案）：记录里只显示签到时间，姓名后缀「（不限次）」 */
    private Boolean unlimited;
    private String lessonType;
    private String project;
    private Long operatorId;
    private String operatorName;
    private String source;
    private Long sessionId;
    private java.time.LocalDateTime consumeTime;
}
