package com.gym.lesson.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 消课记录页补记请假（v1.10.0）：日期与班级从记录关联的课次反查，这里只带选填原因 */
@Data
public class RecordLeaveDTO {

    @Size(max = 100, message = "请假原因不能超过 100 个字")
    private String reason;
}
