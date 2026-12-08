package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 版本数据快照（v1.3.0）：最多保留 3 个版本，供超管凭密码确认后回档 */
@Data
@TableName("data_snapshot")
public class DataSnapshot {

    public static final String TRIGGER_VERSION = "VERSION";
    public static final String TRIGGER_MANUAL = "MANUAL";
    /** 回档前自动留存的当前状态，方便发现误回档时撤销 */
    public static final String TRIGGER_PRE_ROLLBACK = "PRE_ROLLBACK";

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 版本号（如 v1.3.0） */
    private String versionTag;
    /** 存档说明 */
    private String title;
    /** VERSION=版本自动存档 / MANUAL=手工存档 */
    private String triggerType;
    /** 摘要统计 JSON（学员数、消课数、续费数等） */
    private String summaryJson;
    /** 全库业务数据 JSON 快照 */
    private String payloadJson;
    private String operatorName;
    private LocalDateTime createdAt;
}
