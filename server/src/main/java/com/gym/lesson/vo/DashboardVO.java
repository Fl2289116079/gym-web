package com.gym.lesson.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 工作台汇总（PRD FR-02 / 4.2）。字段与前端 DashboardSummary 契约一一对应：
 * todayConsumption / totalStudents / alertStudents / monthRenewalAmount / trend / expiringList，
 * v1.2.0 起管理侧另有 renewalTrend，教练另有 todaySchedule / tomorrowSchedule。
 * 数值口径见 DashboardService 注释；日期均为 yyyy-MM-dd。
 */
@Data
public class DashboardVO {

    /** 今日消课人次（0 点至今；一次签到计 1 人次） */
    private long todayConsumption;

    /** 在册学员数（未归档） */
    private long totalStudents;

    /** 预警学员数（三档任一触发，与学员列表 alertOnly 同口径） */
    private long alertStudents;

    /** 本月续费金额（元） */
    private BigDecimal monthRenewalAmount;

    /** 消课趋势（含今日）：管理侧近 30 天；教练近 90 天（「近三个月签到数量」） */
    private List<TrendPoint> trend;

    /** 到期预警名单：临到期天数内 + 已到期，按到期日升序，至多 20 条 */
    private List<ExpiringItem> expiringList;

    /** 近 90 天逐日续费金额（仅管理侧；前端按 30 / 60 / 90 天切换展示） */
    private List<AmountPoint> renewalTrend;

    /** 教练今日课程提醒（仅教练；按开始时间升序） */
    private List<ScheduleBrief> todaySchedule;

    /** 教练明日课程提醒（仅教练） */
    private List<ScheduleBrief> tomorrowSchedule;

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
    public static class AmountPoint {
        /** yyyy-MM-dd */
        private String date;
        /** 当日续费金额合计（元） */
        private BigDecimal amount;

        public AmountPoint() {
        }

        public AmountPoint(String date, BigDecimal amount) {
            this.date = date;
            this.amount = amount;
        }
    }

    @Data
    public static class ExpiringItem {
        private Long studentId;
        private String name;
        private String project;
        /** 不限次学员恒为 0，前端按 unlimited 显示「不限次」 */
        private Integer lessonCount;
        private Boolean unlimited;
        /** yyyy-MM-dd */
        private String expireDate;
        /** 剩余天数；负数 = 已到期 |daysLeft| 天 */
        private int daysLeft;
    }

    /** 一节课的提醒摘要：课程类型、时间、学员数（PRD 4.15） */
    @Data
    public static class ScheduleBrief {
        private Long scheduleId;
        /** 课程类型（学习项目） */
        private String project;
        /** yyyy-MM-dd */
        private String date;
        /** HH:mm */
        private String startTime;
        /** HH:mm，可空 */
        private String endTime;
        private int studentCount;
    }
}
