package com.gym.lesson.vo;

import lombok.Data;

/** 约课结果（v1.5.0） */
@Data
public class BookingResultVO {

    /** BOOKED 已约上 / WAITING 候补中 */
    private String status;
    private String message;
}
