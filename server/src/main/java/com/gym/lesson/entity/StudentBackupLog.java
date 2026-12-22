package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 月度学员数据本地备份确认记录（v1.3.0） */
@Data
@TableName("student_backup_log")
public class StudentBackupLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 备份月份（yyyy-MM） */
    private String backupMonth;
    /** 所属分馆（v1.5.0） */
    private Long branchId;
    private String fileName;
    /** 保存到的本地建档文件夹名（仅作登记；文件由浏览器保存到用户电脑，未填写时为空） */
    private String folderName;
    private Integer studentCount;
    private Long operatorId;
    private String operatorName;
    private LocalDateTime createdAt;
}
