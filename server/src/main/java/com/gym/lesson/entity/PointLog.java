package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 积分流水（PRD FR-15：只追加、不可修改） */
@Data
@TableName("point_log")
public class PointLog {

    /** 每日上课奖励（随消课自动发放） */
    public static final String TYPE_DAILY_REWARD = "DAILY_REWARD";
    /** 手工增加 */
    public static final String TYPE_MANUAL = "MANUAL";
    /** 手工扣减（v1.2.0：积分可增可减） */
    public static final String TYPE_MANUAL_DEDUCT = "MANUAL_DEDUCT";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    /** 所属分馆（v1.5.0，随学员）：数据层按分馆隔离 */
    private Long branchId;
    /** 积分变动（正=增加，负=消耗） */
    private Integer delta;
    private Integer beforeCount;
    private Integer afterCount;
    private String type;
    private String remark;
    /** 操作账号（为空=系统） */
    private Long operatorId;
    /** 关联的消课记录（上课奖励） */
    private Long recordId;
    /** 上课奖励对应的自然日；与 student_id 组成唯一索引，数据库层兜底防重复发放 */
    private LocalDate rewardDate;
    private LocalDateTime createdAt;
}
