package com.gym.lesson.dto;

import java.math.BigDecimal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 批量消课请求（PRD 4.7.1）。两种传法二选一：
 * - items：每名学员带本次消课数（v1.2.0 起，确认弹窗里可逐人选择）；
 * - studentIds：只传 ID，每人消 1 节（兼容旧调用与单测）。
 * 两者都传时以 items 为准。
 */
@Data
public class BatchConsumeDTO {

    private List<Long> studentIds;

    @Valid
    private List<ConsumeItem> items;

    @Data
    public static class ConsumeItem {

        @NotNull(message = "缺少学员 ID")
        private Long studentId;

        /** 本次消课数，缺省为 1；0.5 步进（v1.9.0 支持按小时扣，如 1.5） */
        @DecimalMin(value = "0.5", message = "本次消课数至少为 0.5")
        @DecimalMax(value = "99", message = "单次消课数不能超过 99")
        @Digits(integer = 2, fraction = 1, message = "本次消课数最多一位小数")
        private BigDecimal count = BigDecimal.ONE;
    }

    /** 本次要消课的学员 ID（去重，保持传入顺序）；没选任何人返回空列表 */
    public List<Long> resolveIds() {
        List<Long> ids = items != null && !items.isEmpty()
                ? items.stream().map(ConsumeItem::getStudentId).toList()
                : studentIds;
        return ids == null ? List.of() : ids.stream().distinct().toList();
    }
}
