package com.gym.lesson.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** 教练补记请假（v1.7.0）：时间不限（课后第二天也能补），已签到的那节退回课时与积分 */
@Data
public class CoachLeaveDTO {

    @NotNull(message = "请选择上课日期")
    private LocalDate date;

    @Size(max = 100, message = "请假原因不能超过 100 个字")
    private String reason;
}
