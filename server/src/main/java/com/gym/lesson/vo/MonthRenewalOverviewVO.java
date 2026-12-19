package com.gym.lesson.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 工作台「本月续费金额」点击进入后的详情数据（v1.3.0）：折线图 + 当月续费学员明细。
 * v1.4.0：可按 date 指定月份（工作台续费折线点击某天跳转过来）、按 coachId 只看某位教练名下学员的续费。
 */
@Data
public class MonthRenewalOverviewVO {

    /** 当前自然月（yyyy-MM） */
    private String month;
    /** 本次查看的锚点日期（yyyy-MM-dd）：折线点击跳转时是点击的那一天，默认今天 */
    private String date;
    /** 教练筛选（v1.4.0，可空）：只统计归属该教练的学员 */
    private Long coachId;
    private String coachName;
    /** 本月续费金额合计 */
    private BigDecimal totalAmount;
    /** 本月续费笔数 */
    private int renewalCount;
    /** 本月续费学员数（按学员去重） */
    private int studentCount;
    /** 本月 1 日至今日的逐日续费金额（折线图） */
    private List<DashboardVO.AmountPoint> monthDailyTrend;
    /** 近 90 天逐日续费金额（折线图支持 30 / 60 / 90 天切换） */
    private List<DashboardVO.AmountPoint> renewalTrend;
    /** 当月续费学员明细（按续费时间倒序） */
    private List<MonthRenewalRecordVO> records;

    @Data
    public static class MonthRenewalRecordVO {
        private Long id;
        private Long studentId;
        private String studentName;
        private String project;
        private String coachName;
        /** 该次续费的卡类型（旧记录无标记时取学员当前卡类型） */
        private boolean unlimited;
        private BigDecimal price;
        private BigDecimal lessonCount;
        private String expireDate;
        private String remark;
        private String operatorName;
        private LocalDateTime renewTime;
    }
}
