package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 积分自定义快捷设置（v1.3.0）：名称 + 增/减分值，便于积分页面一键增减 */
@Data
@TableName("point_preset")
public class PointPreset {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    /** 快捷项名称（如 全勤奖励、迟到扣分） */
    private String name;
    /** 积分变动（正数=增加，负数=扣减，不可为 0） */
    private Integer delta;
    private Integer sort;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
