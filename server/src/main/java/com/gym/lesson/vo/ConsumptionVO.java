package com.gym.lesson.vo;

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
    private Integer beforeCount;
    private Integer afterCount;
    private String lessonType;
    private String project;
    private Long operatorId;
    private String operatorName;
    private String source;
    private Long sessionId;
    private java.time.LocalDateTime consumeTime;
}
