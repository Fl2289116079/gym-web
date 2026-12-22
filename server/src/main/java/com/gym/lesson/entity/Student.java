package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 学员档案（主档，继承单机版全字段 + 归属与归档） */
@Data
@TableName("student")
public class Student {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    private String name;
    private LocalDate birthDate;
    /** 家长联系方式 */
    private String parentPhone;
    /** 学员卡号（v1.6.0 旧系统数据迁移，选填） */
    private String cardNo;
    /** 性别：男/女（v1.6.0，选填） */
    private String gender;
    /**
     * 学员端登录手机号（旧字段，v1.2.0 起停用）。学员账号改用姓名后，账号开通情况一律以
     * sys_user(role=STUDENT, student_id) 为准；列保留只为让回滚旧版 jar 时仍可读写，新代码不要再依赖它。
     */
    private String accountPhone;
    /** 学习项目（字典 PROJECT） */
    private String project;
    /** 剩余课时（实时余额，非负；不限次学员恒为 0，以 unlimited 为准） */
    private BigDecimal lessonCount;
    /** 不限次卡（半年卡）：1=签到只记出勤、不扣课时 */
    private Integer unlimited;
    /** 积分余额（实时，PRD FR-15） */
    private Integer pointCount;
    /** 最近一次发放每日上课积分的日期（同一天只发一次，PRD 6.5.7） */
    private LocalDate lastPointRewardDate;
    /** 课时到期时间 */
    private LocalDate expireDate;
    /** 课时类型（字典 LESSON_TYPE） */
    private String lessonType;
    /** 报名价格 */
    private BigDecimal registrationPrice;
    /** 所属教练 */
    private Long coachId;
    private String remark;
    /** 归档（逻辑删除）：1 已归档 */
    private Integer isArchived;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public boolean hasUnlimitedCard() {
        return unlimited != null && unlimited == 1;
    }
}
