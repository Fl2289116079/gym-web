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

    @TableId(type = IdType.INPUT)
    private String configKey;
    private String configValue;
    private String remark;
    private LocalDateTime updatedAt;
}
