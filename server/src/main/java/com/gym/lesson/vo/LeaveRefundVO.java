package com.gym.lesson.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 补记请假退回的数量（v1.10.0）：教练补记 / 消课记录补记请假时，退回了多少课时与积分 */
@Data
public class LeaveRefundVO {

    /** 退回的课时（没有可退的为 0，如不限次卡学员） */
    private BigDecimal lessonsBack = BigDecimal.ZERO;

    /** 退回的积分（这次消课没发过积分为 0） */
    private int pointsBack;
}
