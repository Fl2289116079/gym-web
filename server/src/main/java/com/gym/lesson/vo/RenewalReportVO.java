package com.gym.lesson.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 续费汇总报表行（按月，PRD 4.9） */
@Data
public class RenewalReportVO {

    /** yyyy-MM */
    private String month;
    /** 续费笔数 */
    private int count;
    /** 续费金额合计 */
    private BigDecimal amount;
    /** 新增课时合计 */
    private BigDecimal lessonTotal;
}
