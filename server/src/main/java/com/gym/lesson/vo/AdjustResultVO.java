package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

/** 课时调整结果 */
@Data
public class AdjustResultVO {

    private Long studentId;
    private String name;
    private BigDecimal before;
    private BigDecimal after;
    private BigDecimal delta;
}
