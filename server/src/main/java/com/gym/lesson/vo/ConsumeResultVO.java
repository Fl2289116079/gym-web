package com.gym.lesson.vo;

import lombok.Data;

/** 批量消课结果（每人一条，PRD 4.7.1 结果反馈） */
@Data
public class ConsumeResultVO {

    private Long studentId;
    private String name;
    private Integer before;
    private Integer after;
}
