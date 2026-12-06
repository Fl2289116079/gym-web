package com.gym.lesson.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/** 批量消课请求（PRD 4.7.1） */
@Data
public class BatchConsumeDTO {

    @NotEmpty(message = "未选择任何学员")
    private List<Long> studentIds;
}
