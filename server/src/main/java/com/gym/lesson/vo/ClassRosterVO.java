package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 课程详情（v1.5.0）：某班某天的一节课，及每名学员这一节的签到情况 */
@Data
public class ClassRosterVO {

    /** 待上课 */
    public static final String STATUS_WAITING = "WAITING";

    private Long classId;
    private String project;
    private Long coachId;
    private String coachName;
    private Integer weekday;
    /** 上课日期 yyyy-MM-dd */
    private String date;
    private String startTime;
    private String endTime;
    private Integer capacity;
    /** 这节课是否已下课后处理完（已自动签到） */
    private boolean processed;
    private List<Item> students = new ArrayList<>();

    @Data
    public static class Item {
        private Long studentId;
        private String name;
        private BigDecimal lessonCount;
        private Boolean unlimited;
        /** FIXED 固定班级 / BOOKING 约课 / WAITLIST 候补补进 */
        private String source;
        /** WAITING 待上课 / SIGNED 已签到 / LEAVE 请假 / SKIPPED 未签到 */
        private String status;
        /** 未签到的原因 */
        private String message;
        private Long bookingId;
        private Long leaveId;
    }
}
