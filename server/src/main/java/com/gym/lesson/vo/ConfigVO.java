package com.gym.lesson.vo;

import lombok.Data;

/** 预警阈值配置聚合（前端 Config 表单直用） */
@Data
public class ConfigVO {

    /** 课时预警阈值（剩余课时 ≤ 该值时预警） */
    private Integer lowLessonThreshold;

    /** 临到期预警天数 */
    private Integer nearExpireDays;
}
