package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 操作日志 */
@Data
@TableName("operation_log")
public class OperationLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long operatorId;
    /** 操作人所属分馆（v1.5.0）；系统自动动作取其业务所属分馆 */
    private Long branchId;
    private String realName;
    /** 动作标识（LOGIN/STUDENT_CREATE/RENEW/CONSUME/...） */
    private String action;
    /** 操作对象摘要 */
    private String target;
    private String detail;
    private String ip;
    private LocalDateTime createdAt;
}
