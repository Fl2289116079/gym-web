package com.gym.lesson.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 消课签到处给学员记当天请假（v1.9.0，V9.0 需求文档）：原因选填 */
@Data
public class StudentLeaveDTO {

    @Size(max = 100, message = "请假原因不能超过 100 个字")
    private String reason;
}
