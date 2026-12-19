package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.AlertUtil;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.RenewalRecordMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.DashboardVO;
import com.gym.lesson.vo.MonthRenewalOverviewVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 工作台汇总（PRD FR-02 / 4.2）。数值口径：
 * - todayConsumption：今日 0 点至今消课人次（一次签到计 1 人次，与 /consumptions/today 同口径）；
 * - totalStudents：未归档在册学员数；
 * - alertStudents / alertList：三档预警任一触发的在册学员，判定统一走 AlertUtil，
 *   与学员列表的着色、alertOnly 过滤同一套口径（v1.4.0 起名单也覆盖三档，不再只列临到期/已到期）；
 * - monthRenewalAmount：本月 1 日 0 点起（半开区间）续费金额合计；
 * - trend：近 90 天（含今日）逐日消课人次，前端按 30 / 60 / 90 天截取
 *   （v1.4.0：管理侧也支持 30/60/90 天切换，此前只给 30 天）；
 * - renewalTrend（v1.2.0，管理侧）：近 90 天逐日续费金额，前端按 30 / 60 / 90 天切换；
 * - todaySchedule / tomorrowSchedule（v1.2.0，教练）：今日、明日课程提醒。
 * 数据范围（PRD 3.2）：管理侧看全馆；教练只看所带学员；学员仅本人消费（馆级指标不可见，防御性置零）。
 * 日期聚合在 Java 侧完成（不使用 DATE() 等方言函数），保证 MySQL8 与 H2 测试库行为一致。
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    /** 续费金额趋势的天数：取三种可切换区间的最大值，前端只做截取 */
    private static final int RENEWAL_TREND_DAYS = 90;
    /** 消课趋势同样一次给足 90 天，两张折线图的前端切换逻辑保持一致 */
    private static final int TREND_DAYS = 90;

    private final StudentMapper studentMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final RenewalRecordMapper renewalMapper;
    private final CoachMapper coachMapper;
    private final SysUserMapper userMapper;
    private final ConsumptionService consumptionService;
    private final ConfigService configService;
    private final ScheduleService scheduleService;
    private final StudentCoachService studentCoachService;

    public DashboardVO summary(LoginUser op) {
        DashboardVO vo = new DashboardVO();
        LocalDate today = LocalDate.now();
        int lowThreshold = configService.lowLessonThreshold();
        int nearExpireDays = configService.nearExpireDays();
        // v1.7.1 分馆长兼任教练：绑定了教练档案的管理账号同样下发今日/明日课程（管理卡片照旧保留，视角取并集）
        boolean coach = op.isCoach();

        // 今日消课人次：教练=所带学员；学员=本人；管理侧=全馆（与消课页"今日"一致）
        vo.setTodayConsumption(consumptionService.todayCount(op));

        // 趋势范围：管理侧=全馆；教练=所带学员（含已归档学员的历史记录，与消课记录页口径一致）；学员=本人
        List<Long> trendStudentIds = switch (op.getRole()) {
            case RoleConst.COACH -> studentCoachService.studentIdsOfCoach(op.getCoachId());
            case RoleConst.STUDENT -> op.getStudentId() == null ? List.<Long>of() : List.of(op.getStudentId());
            default -> null;
        };
        vo.setTrend(buildTrend(trendStudentIds, today, TREND_DAYS));

        // 教练：今日 / 明日上课提醒（课程类型、时间、学员数）
        if (coach) {
            vo.setTodaySchedule(scheduleService.briefs(op.getCoachId(), today));
            vo.setTomorrowSchedule(scheduleService.briefs(op.getCoachId(), today.plusDays(1)));
        }

        // 馆级指标仅管理侧可见（PRD 3.2 数据范围）；教练/学员前端隐藏这些卡片，这里防御性置零
        if (!RoleConst.isManager(op.getRole())) {
            vo.setTotalStudents(0);
            vo.setAlertStudents(0);
            vo.setMonthRenewalAmount(BigDecimal.ZERO);
            vo.setAlertList(List.of());
            return vo;
        }
        vo.setLowLessonThreshold(lowThreshold);
        vo.setNearExpireDays(nearExpireDays);

        List<Student> actives = studentMapper.selectList(
                new LambdaQueryWrapper<Student>().eq(Student::getIsArchived, 0));
        vo.setTotalStudents(actives.size());

        // 在册学员数 + 预警学员数 + 预警名单（三档同口径）
        Map<Long, List<Long>> coachIds = studentCoachService.effectiveCoachIds(actives);
        Map<Long, String> coachNames = studentCoachService.coachNames(actives);
        List<AlertRow> alerts = new ArrayList<>();
        for (Student s : actives) {
            AlertUtil.Alerts a = AlertUtil.of(s.getLessonCount(), s.getExpireDate(),
                    lowThreshold, nearExpireDays, s.hasUnlimitedCard());
            if (a.any()) {
                alerts.add(new AlertRow(s, a));
            }
        }
        vo.setAlertStudents(alerts.size());
        vo.setAlertList(alerts.stream()
                .sorted(ALERT_ORDER)
                .limit(DashboardVO.ALERT_LIST_MAX)
                .map(row -> toAlertItem(row,
                        coachIds.getOrDefault(row.student().getId(), List.of()).isEmpty(),
                        coachNames.get(row.student().getId())))
                .toList());

        // 本月续费金额：[本月 1 日 0 点, 下月 1 日 0 点) 半开区间
        LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
        vo.setMonthRenewalAmount(renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                        .ge(RenewalRecord::getRenewTime, monthStart)
                        .lt(RenewalRecord::getRenewTime, monthStart.plusMonths(1)))
                .stream()
                .map(RenewalRecord::getPrice)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        // 续费金额趋势：近 90 天（含今日）
        vo.setRenewalTrend(buildRenewalTrend(today, null));
        return vo;
    }

    /** 预警名单的一行：学员 + 按当前阈值算好的三档标记 */
    private record AlertRow(Student student, AlertUtil.Alerts alerts) {
    }

    /** 排序：已到期最前，其次临到期，最后课时少/无课时；同一档里越紧急越靠前 */
    private static final Comparator<AlertRow> ALERT_ORDER = Comparator
            .<AlertRow>comparingInt(DashboardService::alertRank)
            .thenComparingInt(DashboardService::alertUrgency)
            .thenComparing(row -> row.student().getExpireDate(),
                    Comparator.<LocalDate>nullsLast(Comparator.<LocalDate>naturalOrder()))
            .thenComparing(row -> row.student().getName() == null ? "" : row.student().getName());

    /** 0 已到期 / 1 临到期 / 2 课时少或无课时 */
    private static int alertRank(AlertRow row) {
        if (row.alerts().expired) {
            return 0;
        }
        return row.alerts().nearExpire ? 1 : 2;
    }

    /** 同一档内的紧急程度（越小越靠前）：已到期/临到期按剩余天数（已到期为负，逾期越久越靠前），课时少按剩余课时 */
    private static int alertUrgency(AlertRow row) {
        if (row.alerts().expired || row.alerts().nearExpire) {
            return (int) row.alerts().daysToExpire;
        }
        // 课时可为 0.5 步进的小数（v1.9.0）：×2 折成整数档比较，排序不受影响
        return row.student().getLessonCount() == null ? 0
                : row.student().getLessonCount().multiply(new BigDecimal(2)).intValue();
    }

    private DashboardVO.AlertItem toAlertItem(AlertRow row, boolean noCoach, String coachName) {
        Student s = row.student();
        AlertUtil.Alerts a = row.alerts();
        DashboardVO.AlertItem item = new DashboardVO.AlertItem();
        item.setStudentId(s.getId());
        item.setName(s.getName());
        item.setProject(s.getProject());
        item.setLessonCount(s.getLessonCount());
        item.setUnlimited(s.hasUnlimitedCard());
        item.setExpireDate(s.getExpireDate() == null ? null : s.getExpireDate().toString());
        item.setDaysLeft((int) a.daysToExpire);
        item.setLowLesson(a.lowLesson);
        item.setNearExpire(a.nearExpire);
        item.setExpired(a.expired);
        item.setNoCoach(noCoach);
        item.setCoachName(coachName);
        return item;
    }

    /** 近 N 天（含今日）逐日消课人次；studentIds 为 null 表示不限学员 */
    private List<DashboardVO.TrendPoint> buildTrend(List<Long> studentIds, LocalDate today, int days) {
        Map<LocalDate, Integer> byDate = new HashMap<>();
        if (studentIds == null || !studentIds.isEmpty()) {
            LambdaQueryWrapper<ConsumptionRecord> w = new LambdaQueryWrapper<ConsumptionRecord>()
                    .ge(ConsumptionRecord::getConsumeTime, AlertUtil.todayStart().minusDays(days - 1L))
                    .lt(ConsumptionRecord::getConsumeTime, AlertUtil.tomorrowStart());
            if (studentIds != null) {
                w.in(ConsumptionRecord::getStudentId, studentIds);
            }
            // 一条记录 = 一次签到 = 1 人次；不限次学员的签到同样计入（PRD 4.7.1）
            for (ConsumptionRecord r : consumptionMapper.selectList(w)) {
                if (r.getConsumeTime() != null) {
                    byDate.merge(r.getConsumeTime().toLocalDate(), 1, Integer::sum);
                }
            }
        }
        List<DashboardVO.TrendPoint> trend = new ArrayList<>(days);
        for (int i = days - 1; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            trend.add(new DashboardVO.TrendPoint(d.toString(), byDate.getOrDefault(d, 0)));
        }
        return trend;
    }

    /** 近 90 天（含今日）逐日续费金额合计；studentIds 非空时只统计这些学员的续费 */
    private List<DashboardVO.AmountPoint> buildRenewalTrend(LocalDate today, Set<Long> studentIds) {
        Map<LocalDate, BigDecimal> byDate = new HashMap<>();
        for (RenewalRecord r : renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                .ge(RenewalRecord::getRenewTime, today.minusDays(RENEWAL_TREND_DAYS - 1L).atStartOfDay())
                .lt(RenewalRecord::getRenewTime, AlertUtil.tomorrowStart()))) {
            if (studentIds != null && (r.getStudentId() == null || !studentIds.contains(r.getStudentId()))) {
                continue;
            }
            if (r.getRenewTime() != null && r.getPrice() != null) {
                byDate.merge(r.getRenewTime().toLocalDate(), r.getPrice(), BigDecimal::add);
            }
        }
        List<DashboardVO.AmountPoint> trend = new ArrayList<>(RENEWAL_TREND_DAYS);
        for (int i = RENEWAL_TREND_DAYS - 1; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            trend.add(new DashboardVO.AmountPoint(d.toString(), byDate.getOrDefault(d, BigDecimal.ZERO)));
        }
        return trend;
    }

    /**
     * 续费详情（v1.3.0，工作台第 4 张卡点击进入）：折线图 + 当月续费学员明细。仅管理侧可用。
     *
     * @param date    锚点日期，决定看哪个月（v1.4.0：工作台续费折线点击某天跳转过来）；空=今天
     * @param coachId 只看归属该教练的学员（v1.4.0：教练详情）；空=全部
     */
    public MonthRenewalOverviewVO monthRenewals(LoginUser op, LocalDate date, Long coachId) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可查看本月续费明细");
        }
        LocalDate today = LocalDate.now();
        LocalDate anchor = date == null ? today : date;
        LocalDate monthFirst = anchor.withDayOfMonth(1);
        LocalDateTime monthStart = monthFirst.atStartOfDay();
        LocalDateTime nextMonthStart = monthStart.plusMonths(1);

        // 按教练筛选：只统计当前归属该教练的学员（含已归档学员的历史续费）
        Set<Long> coachStudentIds = coachId == null ? null
                : new HashSet<>(studentCoachService.studentIdsOfCoach(coachId));
        List<RenewalRecord> renewals = renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                        .ge(RenewalRecord::getRenewTime, monthStart)
                        .lt(RenewalRecord::getRenewTime, nextMonthStart)
                        .orderByDesc(RenewalRecord::getRenewTime)
                        .orderByDesc(RenewalRecord::getId))
                .stream()
                .filter(r -> coachStudentIds == null
                        || (r.getStudentId() != null && coachStudentIds.contains(r.getStudentId())))
                .toList();

        Map<LocalDate, BigDecimal> monthByDate = new HashMap<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (RenewalRecord r : renewals) {
            if (r.getPrice() != null) {
                totalAmount = totalAmount.add(r.getPrice());
                if (r.getRenewTime() != null) {
                    monthByDate.merge(r.getRenewTime().toLocalDate(), r.getPrice(), BigDecimal::add);
                }
            }
        }
        // 当月逐日：本月到今天为止；看历史月份时整月都有
        List<DashboardVO.AmountPoint> monthDaily = new ArrayList<>();
        for (LocalDate d = monthFirst; !d.isAfter(today) && d.isBefore(nextMonthStart.toLocalDate()); d = d.plusDays(1)) {
            monthDaily.add(new DashboardVO.AmountPoint(d.toString(), monthByDate.getOrDefault(d, BigDecimal.ZERO)));
        }

        List<Long> studentIds = renewals.stream().map(RenewalRecord::getStudentId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Student> students = studentIds.isEmpty() ? Collections.emptyMap()
                : studentMapper.selectBatchIds(studentIds).stream()
                        .collect(Collectors.toMap(Student::getId, s -> s, (a, b) -> a));
        Map<Long, String> coachNames = students.isEmpty() ? Map.of()
                : studentCoachService.coachNames(students.values());
        List<Long> opIds = renewals.stream().map(RenewalRecord::getOperatorId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> opNames = opIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(opIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, SysUser::getRealName, (a, b) -> a));

        List<MonthRenewalOverviewVO.MonthRenewalRecordVO> rows = renewals.stream().map(r -> {
            Student st = students.get(r.getStudentId());
            MonthRenewalOverviewVO.MonthRenewalRecordVO item = new MonthRenewalOverviewVO.MonthRenewalRecordVO();
            item.setId(r.getId());
            item.setStudentId(r.getStudentId());
            item.setStudentName(st == null ? "已删除学员" : st.getName());
            item.setProject(st == null ? "" : st.getProject());
            item.setCoachName(st == null ? null : coachNames.get(st.getId()));
            boolean isUnlimited = r.getUnlimited() != null
                    ? r.getUnlimited() == 1
                    : (st != null && st.hasUnlimitedCard());
            item.setUnlimited(isUnlimited);
            item.setPrice(r.getPrice() == null ? BigDecimal.ZERO : r.getPrice());
            item.setLessonCount(r.getLessonCount() == null ? BigDecimal.ZERO : r.getLessonCount());
            item.setExpireDate(r.getExpireDate() == null ? null : r.getExpireDate().toString());
            item.setRemark(r.getRemark() == null ? "" : r.getRemark());
            item.setOperatorName(r.getOperatorId() == null ? null : opNames.get(r.getOperatorId()));
            item.setRenewTime(r.getRenewTime());
            return item;
        }).toList();

        MonthRenewalOverviewVO vo = new MonthRenewalOverviewVO();
        vo.setMonth(anchor.format(DateTimeFormatter.ofPattern("yyyy-MM")));
        vo.setDate(anchor.toString());
        vo.setCoachId(coachId);
        if (coachId != null) {
            Coach coach = coachMapper.selectById(coachId);
            vo.setCoachName(coach == null ? null : coach.getName());
        }
        vo.setTotalAmount(totalAmount);
        vo.setRenewalCount(renewals.size());
        vo.setStudentCount(studentIds.size());
        vo.setMonthDailyTrend(monthDaily);
        vo.setRenewalTrend(buildRenewalTrend(today, coachStudentIds));
        vo.setRecords(rows);
        return vo;
    }
}
