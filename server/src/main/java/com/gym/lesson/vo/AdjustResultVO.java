package com.gym.lesson.vo;

import lombok.Data;

/** 课时调整结果 */
@Data
public class AdjustResultVO {

    private Long studentId;
    private String name;
    private Integer before;
    private Integer after;
    private Integer delta;
}
