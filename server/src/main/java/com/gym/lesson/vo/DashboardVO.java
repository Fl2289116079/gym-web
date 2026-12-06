package com.gym.lesson.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 工作台汇总（PRD FR-02 / 4.2）。字段与前端 DashboardSummary 契约一一对应：
 * todayConsumption / totalStudents / alertStudents / monthRenewalAmount / trend / expiringList。
 * 数值口径见 DashboardService 注释；日期均为 yyyy-MM-dd。
 */
@Data
public class DashboardVO {

    /** 今日消课人次（0 点至今） */
    private long todayConsumption;

    /** 在册学员数（未归档） */
    private long totalStudents;

    /** 预警学员数（三档任一触发，与学员列表 alertOnly 同口径） */
    private long alertStudents;

    /** 本月续费金额（元） */
    private BigDecimal monthRenewalAmount;

    /** 近 30 天消课趋势（含今日，共 30 个点） */
    private List<TrendPoint> trend;

    /** 到期预警名单：临到期天数内 + 已到期，按到期日升序，至多 20 条 */
    private List<ExpiringItem> expiringList;

    @Data
    public static class TrendPoint {
        /** yyyy-MM-dd */
        private String date;
        private int count;

        public TrendPoint() {
        }

        public TrendPoint(String date, int count) {
            this.date = date;
            this.count = count;
        }
    }

    @Data
    public static class ExpiringItem {
        private Long studentId;
        private String name;
        private String project;
        private Integer lessonCount;
        /** yyyy-MM-dd */
        private String expireDate;
        /** 剩余天数；负数 = 已到期 |daysLeft| 天 */
        private int daysLeft;
    }
}
