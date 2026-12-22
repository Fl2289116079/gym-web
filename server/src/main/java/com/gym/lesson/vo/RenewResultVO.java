package com.gym.lesson.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 续费结果反馈（PRD 4.5：展示前后变化与新到期时间） */
@Data
public class RenewResultVO {

    private Long studentId;
    private String name;
    private BigDecimal before;
    private BigDecimal after;
    private BigDecimal price;
    private BigDecimal lessonCount;
    private String expireDate;
    /** 不限次卡：续费只延长有效期，before/after 与 lessonCount 均为 0 */
    private Boolean unlimited;
}
