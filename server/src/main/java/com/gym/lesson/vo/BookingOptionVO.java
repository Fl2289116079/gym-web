package com.gym.lesson.vo;

import lombok.Data;

import java.util.List;

/** 学员端「约课」里可选的一个班级（v1.5.0）：某天的一节课及名额情况 */
@Data
public class BookingOptionVO {

    private Long classId;
    /** yyyy-MM-dd */
    private String date;
    private Integer weekday;
    private String startTime;
    private String endTime;
    private String project;
    private String coachName;
    /** 最高人数；空=不限人数 */
    private Integer capacity;
    /** 剩余名额；不限人数或本人已在班内时为空 */
    private Integer seatsLeft;
    /** 是否已在本班（固定班级、已约或候补中） */
    private boolean mine;
    private Long bookingId;
    /** 已约 / 候补中时的状态：BOOKED / WAITING */
    private String bookingStatus;
    /** 现在可以直接约 */
    private boolean bookable;
    /** 班级已满，现在可以候补 */
    private boolean waitlistable;
    private String note;
    /** 可被调换的原班级（这一周本人的固定课程，还没上） */
    private List<FromOption> fromOptions;

    @Data
    public static class FromOption {
        private Long classId;
        private String label;
    }
}
