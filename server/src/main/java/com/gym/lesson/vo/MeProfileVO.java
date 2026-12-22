package com.gym.lesson.vo;

import java.math.BigDecimal;

import com.gym.lesson.entity.Student;
import lombok.Data;

/** 学员端「我的」首页数据（PRD 4.11：本人档案 + 课时 + 预警标记 + 积分余额） */
@Data
public class MeProfileVO {

    private Long studentId;
    private String name;
    private String project;
    private BigDecimal lessonCount;
    /** 不限次卡（半年卡）：学员端课时处显示「半年卡不限次」，不显示数字 */
    private Boolean unlimited;
    private String expireDate;
    private Boolean lowLesson;
    private Boolean nearExpire;
    private Boolean expired;
    /** 积分余额（PRD FR-15） */
    private Integer pointCount;

    public static MeProfileVO from(Student s, int lowLessonThreshold, int nearExpireDays) {
        StudentVO v = StudentVO.from(s, null, lowLessonThreshold, nearExpireDays);
        MeProfileVO m = new MeProfileVO();
        m.setStudentId(v.getId());
        m.setName(v.getName());
        m.setProject(v.getProject());
        m.setLessonCount(v.getLessonCount());
        m.setUnlimited(v.getUnlimited());
        m.setExpireDate(v.getExpireDate());
        m.setLowLesson(v.getLowLesson());
        m.setNearExpire(v.getNearExpire());
        m.setExpired(v.getExpired());
        m.setPointCount(v.getPointCount());
        return m;
    }
}
