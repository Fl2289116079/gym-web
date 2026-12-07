package com.gym.lesson.vo;

import lombok.Data;

import java.util.List;

/** 排课行（PRD 4.14 FR-16）：一节课的课程类型、时间、教练与上课学员 */
@Data
public class ScheduleVO {

    private Long scheduleId;
    private Long coachId;
    private String coachName;
    /** 课程类型（学习项目） */
    private String project;
    /** yyyy-MM-dd */
    private String lessonDate;
    /** HH:mm */
    private String startTime;
    /** HH:mm，可空 */
    private String endTime;
    private int studentCount;
    private List<StudentRef> students;

    @Data
    public static class StudentRef {
        private Long studentId;
        private String name;
    }
}
