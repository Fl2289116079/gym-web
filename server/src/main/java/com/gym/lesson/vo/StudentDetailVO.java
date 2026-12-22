package com.gym.lesson.vo;

import java.math.BigDecimal;

import lombok.Data;

import java.util.List;

/** 学员详情：档案 + 续费历史 + 消课历史 + 课时调整留痕（PRD 4.3） */
@Data
public class StudentDetailVO {

    private StudentVO student;

    private List<RenewalVO> renewals;

    /** 续费累计小结（沿用单机版） */
    private Integer renewalCount;
    private String renewalTotalPrice;
    private BigDecimal renewalTotalLessons;

    /** 最近消课记录（第一页，pageSize 由服务层控制） */
    private PageRecords recentRecords;

    /** 课时调整留痕 */
    private List<AdjustLogVO> adjustLogs;

    private List<ConsumeResultVO> todayConsumedCount;

    @lombok.Data
    public static class PageRecords {
        private long total;
        private List<ConsumptionVO> list;
    }
}
