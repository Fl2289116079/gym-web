package com.gym.lesson.vo;

import lombok.Data;

/** 积分栏目（v1.2.0）的学员行：按姓名排序的学员及其积分余额 */
@Data
public class PointStudentVO {

    private Long studentId;
    private String name;
    private String project;
    private String coachName;
    private Integer pointCount;
}
