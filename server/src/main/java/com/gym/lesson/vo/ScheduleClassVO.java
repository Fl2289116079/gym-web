package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/** 班级（v1.5.0）：每周固定时间上课的一个班 */
@Data
public class ScheduleClassVO {

    private Long classId;
    private Long coachId;
    private String coachName;
    /** 课程类型（学习项目） */
    private String project;
    /** 周几：1=周一 … 7=周日 */
    private Integer weekday;
    private String startTime;
    private String endTime;
    /** 最高人数；空=不限人数 */
    private Integer capacity;
    /** 1 启用 0 停用 */
    private Integer status;
    /** 生效日期（含） */
    private LocalDate validFrom;
    /** 在册固定学员数 */
    private int studentCount;
    private List<StudentRef> students;

    @Data
    public static class StudentRef {
        private Long studentId;
        private String name;
        private String project;
        private BigDecimal lessonCount;
        private Boolean unlimited;
    }
}
