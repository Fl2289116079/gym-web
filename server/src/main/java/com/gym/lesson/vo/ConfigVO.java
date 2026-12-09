package com.gym.lesson.vo;

import lombok.Data;

/** 参数配置聚合（前端 Config 表单直用）：预警阈值 + 每日上课积分 */
@Data
public class ConfigVO {

    /** 课时预警阈值（剩余课时 ≤ 该值时预警） */
    private Integer lowLessonThreshold;

    /** 临到期预警天数 */
    private Integer nearExpireDays;

    /** 每日上课积分（v1.4.0）：每名学员每个自然日首次签到消课获得的积分，0 表示不发 */
    private Integer dailyPointReward;
}
