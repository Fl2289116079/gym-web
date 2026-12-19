package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

/** 批量消课结果（每人一条，PRD 4.7.1 结果反馈） */
@Data
public class ConsumeResultVO {

    private Long studentId;
    private String name;
    /** 不限次卡：本次只签到、未扣课时（before/after 均为 0） */
    private Boolean unlimited;
    /** 本次消课数（不限次学员为 0） */
    private BigDecimal count;
    private BigDecimal before;
    private BigDecimal after;
    /** 本次发放的每日上课积分（0 = 今日已发放，PRD 4.13 规则 2） */
    private Integer pointDelta;
}
