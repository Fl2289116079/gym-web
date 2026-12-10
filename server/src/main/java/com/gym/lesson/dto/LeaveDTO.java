package com.gym.lesson.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** 学员端请假（v1.5.0）：须在上课 1 小时前；请假的那节课不自动签到 */
@Data
public class LeaveDTO {

    @NotNull(message = "请选择班级")
    private Long classId;

    @NotNull(message = "请选择上课日期")
    private LocalDate date;

    @Size(max = 100, message = "请假原因不能超过 100 个字")
    private String reason;
}
