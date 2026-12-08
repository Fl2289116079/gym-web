package com.gym.lesson.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/** 版本数据快照条目（v1.3.0，不包含大数据量 payloadJson） */
@Data
public class SnapshotVO {

    private Long id;
    private String versionTag;
    private String title;
    private String triggerType;
    /** 摘要统计：students / consumptions / renewals / pointLogs / schedules / coaches */
    private Map<String, Integer> summary;
    private String operatorName;
    private LocalDateTime createdAt;
}
