package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

/** 消课汇总报表行（时间段 × 项目 / 教练，PRD 4.9）。人次按签到次数计，总课时按本次消课数求和 */
@Data
public class ConsumptionReportVO {

    /** 项目名或教练名 */
    private String dimension;
    /** 消课人次（签到次数；一人一次消多节仍计 1 人次） */
    private int count;
    /** 消课总课时 */
    private BigDecimal lessonTotal;
}
