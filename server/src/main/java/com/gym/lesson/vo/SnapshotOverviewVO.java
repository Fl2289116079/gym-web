package com.gym.lesson.vo;

import lombok.Data;

import java.util.List;

/** 超管版本数据快照列表与回档开关状态（v1.3.0） */
@Data
public class SnapshotOverviewVO {

    private String currentVersion;
    private int maxSnapshots;
    /** 服务端回档总开关（gym.rollback-enabled，默认 false） */
    private boolean rollbackEnabled;
    private List<SnapshotVO> snapshots;
}
