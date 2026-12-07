package com.gym.lesson.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 学员活跃度报表行（学员 × 时间段，PRD 4.9）：区间内没有签到记录的学员次数为 0，便于识别流失学员 */
@Data
public class ActiveStudentVO {

    private Long studentId;
    private String name;
    private String project;
    private String coachName;
    /** 区间内签到次数 */
    private int consumeCount;
    /** 区间内最近一次上课时间；区间内没上过课为空 */
    private LocalDateTime lastConsumeTime;
}
