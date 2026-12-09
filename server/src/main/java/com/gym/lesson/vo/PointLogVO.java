package com.gym.lesson.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 积分流水行（联表结果）。operatorName 为空表示系统发放（如学员自助签到触发的上课奖励）。
 */
@Data
public class PointLogVO {

    private Long id;
    private Long studentId;
    /** 积分变动：正=增加，负=消耗 */
    private Integer delta;
    private Integer beforeCount;
    private Integer afterCount;
    /** DAILY_REWARD 每日上课奖励 / MANUAL 手工增加 */
    private String type;
    private String remark;
    private Long operatorId;
    private String operatorName;
    private Long recordId;
    private LocalDateTime createdAt;
}
