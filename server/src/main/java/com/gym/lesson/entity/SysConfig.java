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

    @TableId(type = IdType.INPUT)
    private String configKey;
    private String configValue;
    private String remark;
    private LocalDateTime updatedAt;
}
