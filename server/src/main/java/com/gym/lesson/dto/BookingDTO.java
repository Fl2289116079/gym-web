package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** 学员端约课（v1.5.0）：临时调到课表里的其它班级，只改当次课 */
@Data
public class BookingDTO {

    @NotNull(message = "请选择班级")
    private Long classId;

    @NotNull(message = "请选择上课日期")
    private LocalDate date;

    /** 被调换的原班级（这一周原班级的课不自动签到）；不传时，本人这一周只有一节原课就自动调换那一节 */
    private Long fromClassId;

    /** 班级已满时是否改为候补 */
    private Boolean waitlistOk;

    @Size(max = 100, message = "备注不能超过 100 个字")
    private String remark;
}
