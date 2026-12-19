package com.gym.lesson.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 工作台汇总（PRD FR-02 / 4.2）。字段与前端 DashboardSummary 契约一一对应：
 * todayConsumption / totalStudents / alertStudents / monthRenewalAmount / trend / alertList，
 * 管理侧另有 renewalTrend，教练另有 todaySchedule / tomorrowSchedule。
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

    /**
     * 消课趋势（含今日）：管理侧与教练统一返回近 90 天的逐日消课人次，
     * 前端按 30 / 60 / 90 天截取展示（v1.4.0 管理侧补上 30/60/90 切换）。
     */
    private List<TrendPoint> trend;

    /**
     * 预警名单（v1.4.0 起覆盖三档：已到期 / 临到期 / 课时少·无课时），与「预警学员数」同口径。
     * 此前只列临到期与已到期，学员管理里因课时少标了预警的学员在这里找不到。
     * 按紧急程度排序，至多 {@value #ALERT_LIST_MAX} 条，其余经「查看全部预警学员」跳学员列表。
     */
    private List<AlertItem> alertList;

    /** 近 90 天逐日续费金额（仅管理侧；前端按 30 / 60 / 90 天切换展示） */
    private List<AmountPoint> renewalTrend;

    /** 教练今日课程提醒（仅教练；按开始时间升序） */
    private List<ScheduleBrief> todaySchedule;

    /** 教练明日课程提醒（仅教练） */
    private List<ScheduleBrief> tomorrowSchedule;

    /** 当前生效的两项预警阈值（管理侧）：前端据此写名单标题与标签文案，不写死 3 / 7 */
    private Integer lowLessonThreshold;

    private Integer nearExpireDays;

    /** 预警名单最多返回条数 */
    public static final int ALERT_LIST_MAX = 20;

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

    /** 预警名单的一行：三档标记由服务端按当前阈值算好，前端只管着色 */
    @Data
    public static class AlertItem {
        private Long studentId;
        private String name;
        private String project;
        /** 不限次学员恒为 0，前端按 unlimited 显示「不限次」 */
        private BigDecimal lessonCount;
        private Boolean unlimited;
        /** yyyy-MM-dd */
        private String expireDate;
        /** 剩余天数；负数 = 已到期 |daysLeft| 天 */
        private int daysLeft;
        /** 课时少（剩余 ≤ 阈值，不限次学员不计） */
        private Boolean lowLesson;
        /** 临到期（0 ≤ 剩余天数 ≤ 阈值） */
        private Boolean nearExpire;
        /** 已到期 */
        private Boolean expired;
        /** 没有任何所属教练（教练账号被删除后释放）：页面标蓝色 */
        private Boolean noCoach;
        /** 所属教练姓名（多名顿号拼接） */
        private String coachName;
    }

    /** 一节课的提醒摘要（v1.5.0 起来自每周循环的班级）：课程类型、时间、周几、学员数；点整行进入课程详情 */
    @Data
    public static class ScheduleBrief {
        private Long classId;
        /** 课程类型（学习项目） */
        private String project;
        /** yyyy-MM-dd */
        private String date;
        /** 周几：1=周一 … 7=周日 */
        private Integer weekday;
        /** HH:mm */
        private String startTime;
        /** HH:mm */
        private String endTime;
        private int studentCount;
    }
}
