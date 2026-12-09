package com.gym.lesson.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 月度学员数据本地备份确认入参（v1.3.0） */
@Data
public class MonthlyBackupConfirmDTO {

    @Size(max = 120, message = "文件名过长")
    private String fileName;

    @Size(max = 120, message = "文件夹名过长")
    private String folderName;
}
