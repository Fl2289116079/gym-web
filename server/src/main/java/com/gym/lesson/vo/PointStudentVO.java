package com.gym.lesson.vo;

import lombok.Data;

/** 积分栏目（v1.2.0）的学员行：按姓名排序的学员及其积分余额 */
@Data
public class PointStudentVO {

    private Long studentId;
    /** 所属分馆（v1.5.0：超管看全部时据此显示分馆来源） */
    private Long branchId;
    private String name;
    private String project;
    private String coachName;
    private Integer pointCount;
    /** 没有任何所属教练（v1.4.0，教练账号被删除后释放）：页面标蓝色 */
    private Boolean noCoach;
}
