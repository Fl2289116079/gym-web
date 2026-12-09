package com.gym.lesson.vo;

import lombok.Data;

/** 学员端「课程内容」的一节课（v1.4.0，PRD 4.11）：上课时间、课程类型、所属教练、本次课程奖励积分 */
@Data
public class MeCourseVO {

    private Long scheduleId;
    /** yyyy-MM-dd */
    private String date;
    /** HH:mm */
    private String startTime;
    /** HH:mm，可空（排课时结束时间选填） */
    private String endTime;
    /** 课程类型（学习项目：跆拳道 / 空手道 / 私教等） */
    private String project;
    /** 所属教练姓名；教练档案已不存在时为空 */
    private String coachName;
    /** 本次课程奖励的积分（每日首次签到消课的额度，取当前配置；0 表示当前不发） */
    private int reward;
    /** 今天的上课积分是否已领取（已领取时这天后面的课不再重复得分） */
    private boolean rewardedToday;
}
