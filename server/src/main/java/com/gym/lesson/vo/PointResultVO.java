package com.gym.lesson.vo;

import lombok.Data;

/** 积分增加结果（变动前后余额） */
@Data
public class PointResultVO {

    private Long studentId;
    private String name;
    private Integer before;
    private Integer after;
    private Integer delta;
}
