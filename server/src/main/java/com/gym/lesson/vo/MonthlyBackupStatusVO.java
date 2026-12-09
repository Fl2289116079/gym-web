package com.gym.lesson.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 月度学员数据本地备份状态（v1.3.0） */
@Data
public class MonthlyBackupStatusVO {

    /** 当前自然月（yyyy-MM） */
    private String currentMonth;
    /** 本月是否已手动确认备份 */
    private boolean backedUpThisMonth;
    /** 当前在册学员数 */
    private long studentCount;
    /** 最近一次备份时间 */
    private LocalDateTime lastBackupAt;
    /** 最近一次备份确认人 */
    private String lastBackupBy;
    /** 最近一次备份文件名 */
    private String lastFileName;
    /** 最近一次使用的本地建档文件夹名 */
    private String lastFolderName;
    /** 最近 12 条备份记录 */
    private List<BackupLogItem> recentLogs;

    @Data
    public static class BackupLogItem {
        private Long id;
        private String backupMonth;
        private String fileName;
        private String folderName;
        private Integer studentCount;
        private String operatorName;
        private LocalDateTime createdAt;
    }
}
