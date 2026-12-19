package com.gym.lesson.common;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 三档预警判定（继承单机版 AlertService 语义，阈值可配置）：
 * lowLesson  课时少（剩余课时 ≤ 阈值，默认 3）
 * nearExpire 临到期（0 ≤ 距到期天数 ≤ 阈值，默认 7）
 * expired    已到期（距到期天数 < 0）
 */
public final class AlertUtil {

    private AlertUtil() {
    }

    public static class Alerts {
        public boolean lowLesson;
        public boolean nearExpire;
        public boolean expired;
        public long daysToExpire;

        public boolean any() {
            return lowLesson || nearExpire || expired;
        }
    }

    public static Alerts of(BigDecimal lessonCount, LocalDate expireDate,
                           int lowLessonThreshold, int nearExpireDays) {
        return of(lessonCount, expireDate, lowLessonThreshold, nearExpireDays, false);
    }

    /**
     * 不限次卡没有课时余额，不触发「课时少」；临到期与已到期照常按到期日计算。
     * 学员列表的 alertOnly 过滤（StudentService#baseWrapper）与这里必须同口径。
     */
    public static Alerts of(BigDecimal lessonCount, LocalDate expireDate,
                           int lowLessonThreshold, int nearExpireDays, boolean unlimited) {
        Alerts a = new Alerts();
        BigDecimal count = lessonCount == null ? BigDecimal.ZERO : lessonCount;
        a.lowLesson = !unlimited && count.compareTo(BigDecimal.valueOf(lowLessonThreshold)) <= 0;
        a.daysToExpire = 9999;
        if (expireDate != null) {
            a.daysToExpire = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), expireDate);
        }
        a.nearExpire = a.daysToExpire >= 0 && a.daysToExpire <= nearExpireDays;
        a.expired = a.daysToExpire < 0;
        return a;
    }

    /** 今日零点 */
    public static LocalDateTime todayStart() {
        return LocalDate.now().atStartOfDay();
    }

    /** 明日零点（区间上界，开区间用法） */
    public static LocalDateTime tomorrowStart() {
        return LocalDate.now().plusDays(1).atStartOfDay();
    }
}
