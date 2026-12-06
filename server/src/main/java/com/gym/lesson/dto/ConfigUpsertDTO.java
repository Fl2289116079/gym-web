package com.gym.lesson.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 参数配置更新（预警阈值等） */
@Data
public class ConfigUpsertDTO {

    @NotBlank(message = "缺少配置键")
    private String configKey;

    @NotBlank(message = "缺少配置值")
    private String configValue;
}
