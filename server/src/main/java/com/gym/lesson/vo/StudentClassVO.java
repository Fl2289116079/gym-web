package com.gym.lesson.vo;

import lombok.Data;

/** 学员所在的一个固定班级（v1.5.0）：学员列表、详情与编辑表单里的「课程时间」 */
@Data
public class StudentClassVO {

    private Long classId;
    /** 周几：1=周一 … 7=周日 */
    private Integer weekday;
    private String startTime;
    private String endTime;
    private String project;
    private String coachName;
    /** 班级状态：1 启用 0 停用 */
    private Integer status;
}
