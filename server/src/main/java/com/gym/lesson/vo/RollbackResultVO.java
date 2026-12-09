package com.gym.lesson.vo;

import lombok.Data;

/** 数据回档结果（v1.3.0） */
@Data
public class RollbackResultVO {

    private Long snapshotId;
    private String versionTag;
    private String title;
    private int studentCount;
    private int consumptionCount;
    private int renewalCount;
}
