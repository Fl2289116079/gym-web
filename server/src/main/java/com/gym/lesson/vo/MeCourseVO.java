package com.gym.lesson.vo;

import lombok.Data;

/**
 * 学员端「课程内容」的一节课（v1.5.0 重写）：上课时间、课程类型、所属教练、本次课程奖励积分，
 * 以及这一节的类型（固定班级 / 约课 / 候补）、状态和可做的操作（请假、取消约课）。
 */
@Data
public class MeCourseVO {

    private Long classId;
    /** yyyy-MM-dd */
    private String date;
    /** 周几：1=周一 … 7=周日 */
    private Integer weekday;
    private String startTime;
    private String endTime;
    private String project;
    private String coachName;
    /** 本次课程奖励的积分（取当前配置；0 表示当前不发） */
    private int reward;
    /** 上课奖励当天是否已领取 */
    private boolean rewardedToday;
    /** FIXED 固定班级 / BOOKING 约课 / WAITLIST 候补中 */
    private String type;
    /** PENDING 待上课 / SIGNED 已签到 / LEAVE 已请假 / SKIPPED 未签到 */
    private String status;
    private Long bookingId;
    private Long leaveId;
    /** 现在能否请假（上课 1 小时前） */
    private boolean canLeave;
    /** 现在能否取消约课（上课前） */
    private boolean canCancelBooking;
}
