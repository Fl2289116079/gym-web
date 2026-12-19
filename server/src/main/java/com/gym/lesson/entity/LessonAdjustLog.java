package com.gym.lesson.entity;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 课时调整留痕（调整不可篡改，仅追加） */
@Data
@TableName("lesson_adjust_log")
public class LessonAdjustLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    /** 所属分馆（v1.5.0，随学员） */
    private Long branchId;
    /** 调整量（正负） */
    private BigDecimal delta;
    private BigDecimal beforeCount;
    private BigDecimal afterCount;
    /** 调整原因（必填） */
    private String reason;
    private Long operatorId;
    private LocalDateTime createdAt;
}
