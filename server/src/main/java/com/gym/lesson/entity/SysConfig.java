package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 参数配置（预警阈值等） */
@Data
@TableName("sys_config")
public class SysConfig {

    public static final String KEY_LOW_LESSON_THRESHOLD = "LOW_LESSON_THRESHOLD";
    public static final String KEY_NEAR_EXPIRE_DAYS = "NEAR_EXPIRE_DAYS";
    /** 每日上课积分（v1.4.0 起可配置，默认 300；此前是代码里的固定值） */
    public static final String KEY_DAILY_POINT_REWARD = "DAILY_POINT_REWARD";

    /** 篝火晚会活动页（v2.3.1 起，限时的活动展示）：是否显示 / 标题 / 开放角色（逗号分隔） */
    public static final String KEY_ACTIVITY_BONFIRE_ENABLED = "ACTIVITY_BONFIRE_ENABLED";
    public static final String KEY_ACTIVITY_BONFIRE_TITLE = "ACTIVITY_BONFIRE_TITLE";
    public static final String KEY_ACTIVITY_BONFIRE_ROLES = "ACTIVITY_BONFIRE_ROLES";

    @TableId(type = IdType.INPUT)
    private String configKey;
    private String configValue;
    private String remark;
    private LocalDateTime updatedAt;
}
