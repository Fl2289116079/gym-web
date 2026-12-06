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
    /** 学员端登录手机号（可开账号） */
    private String accountPhone;
    /** 学习项目（字典 PROJECT） */
    private String project;
    /** 剩余课时（实时余额，非负） */
    private Integer lessonCount;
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
}
