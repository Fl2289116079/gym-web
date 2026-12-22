package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

/** 消课前预检项（确认弹窗数据：当日已消课次数提示，PRD 4.7.1 规则 4） */
@Data
public class PrecheckItemVO {

    private Long studentId;
    private String name;
    private String project;
    private BigDecimal lessonCount;
    /** 不限次卡：签到只记出勤、不扣课时，弹窗里不出现「本次消课数」 */
    private Boolean unlimited;
    /** 该学员当日已消课次数 */
    private Long todayCount;
    /** 本次消课可获得的每日上课积分（0 = 今日已发放，PRD 4.13 规则 2） */
    private Integer pointReward;
    /** 是否满足消课条件（不限次，或课时 > 0） */
    private Boolean sufficient;
    private Boolean lowLesson;
    private Boolean nearExpire;
    private Boolean expired;
    /** 今天还没下的一节课（v1.5.0），如「周四 18:00–19:30 跆拳道」；下课后系统自动签到，无需手动消课。没有则为空 */
    private String scheduleToday;
}
