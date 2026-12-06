package com.gym.lesson.dto;

import com.gym.lesson.common.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/** 操作日志查询 */
@Data
@EqualsAndHashCode(callSuper = true)
public class LogQueryDTO extends PageParam {

    /** 动作标识前缀过滤（如 LOGIN / STUDENT） */
    private String action;

    private LocalDate start;

    private LocalDate end;
}
