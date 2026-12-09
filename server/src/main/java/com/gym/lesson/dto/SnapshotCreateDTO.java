package com.gym.lesson.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 超管手工创建数据版本存档入参（v1.3.0） */
@Data
public class SnapshotCreateDTO {

    @Size(max = 100, message = "存档说明不能超过 100 个字")
    private String title;
}
