package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 消课记录（每消 1 课时一条） */
@Data
@TableName("consumption_record")
public class ConsumptionRecord {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    /** 任课教练（批量消课时为发起教练，可为空） */
    private Long coachId;
    /** 消课前课时快照 */
    private Integer beforeCount;
    /** 消课后课时快照 */
    private Integer afterCount;
    private String lessonType;
    private String project;
    /** 操作账号（批量消课） */
    private Long operatorId;
    /** BATCH 批量 / SCAN 扫码 / IMPORT 导入 */
    private String source;
    /** 课堂签到会话 ID（扫码来源） */
    private Long sessionId;
    private LocalDateTime consumeTime;
}
