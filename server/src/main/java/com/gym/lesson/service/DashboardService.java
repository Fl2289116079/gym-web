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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 工作台汇总（PRD FR-02 / 4.2）。数值口径：
 * - todayConsumption：今日 0 点至今消课人次（一次签到计 1 人次，与 /consumptions/today 同口径）；
 * - totalStudents：未归档在册学员数；
 * - alertStudents：课时 ≤ lowLessonThreshold（不限次学员不计）或到期日 ≤ 今天 + nearExpireDays
 *   （与学员列表 alertOnly 同口径）；
 * - monthRenewalAmount：本月 1 日 0 点起（半开区间）续费金额合计；
 * - trend：管理侧近 30 天、教练近 90 天（含今日）逐日消课人次；
 * - expiringList：到期日 ≤ 今天 + nearExpireDays 的在册学员，按到期日升序至多 20 条；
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

    private final StudentMapper studentMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final RenewalRecordMapper renewalMapper;
    private final CoachMapper coachMapper;
    private final SysUserMapper userMapper;
    private final ConsumptionService consumptionService;
    private final ConfigService configService;
    private final ScheduleService scheduleService;

    public DashboardVO summary(LoginUser op) {
        DashboardVO vo = new DashboardVO();
        LocalDate today = LocalDate.now();
        LocalDate nearDeadline = today.plusDays(configService.nearExpireDays());
        int lowThreshold = configService.lowLessonThreshold();
        boolean coach = RoleConst.COACH.equals(op.getRole());

        // 今日消课人次：教练=所带学员；学员=本人；管理侧=全馆（与消课页"今日"一致）
        vo.setTodayConsumption(consumptionService.todayCount(op));

        // 趋势范围：管理侧=全馆近 30 天；教练=所带学员近 90 天（含已归档学员的历史记录，与消课记录页口径一致）；学员=本人
        List<Long> trendStudentIds = switch (op.getRole()) {
            case RoleConst.COACH -> studentMapper.selectList(
                    new LambdaQueryWrapper<Student>().eq(Student::getCoachId, op.getCoachId()))
                    .stream().map(Student::getId).toList();
            case RoleConst.STUDENT -> op.getStudentId() == null ? List.<Long>of() : List.of(op.getStudentId());
            default -> null;
        };
        vo.setTrend(buildTrend(trendStudentIds, today, coach ? 90 : 30));

        // 教练：今日 / 明日上课提醒（课程类型、时间、学员数）
        if (coach) {
            vo.setTodaySchedule(scheduleService.briefsOf(op.getCoachId(), today));
            vo.setTomorrowSchedule(scheduleService.briefsOf(op.getCoachId(), today.plusDays(1)));
        }

        // 馆级指标仅管理侧可见（PRD 3.2 数据范围）；教练/学员前端隐藏这些卡片，这里防御性置零
        if (!RoleConst.isManager(op.getRole())) {
            vo.setTotalStudents(0);
            vo.setAlertStudents(0);
            vo.setMonthRenewalAmount(BigDecimal.ZERO);
            vo.setExpiringList(List.of());
            return vo;
        }

        // 在册学员数 + 预警学员数
        List<Student> actives = studentMapper.selectList(
                new LambdaQueryWrapper<Student>().eq(Student::getIsArchived, 0));
        vo.setTotalStudents(actives.size());
        vo.setAlertStudents(actives.stream()
                .filter(s -> triggered(s, lowThreshold, nearDeadline))
                .count());

        // 本月续费金额：[本月 1 日 0 点, 下月 1 日 0 点) 半开区间
        LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
        List<RenewalRecord> renewals = renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                .ge(RenewalRecord::getRenewTime, monthStart)
                .lt(RenewalRecord::getRenewTime, monthStart.plusMonths(1)));
        vo.setMonthRenewalAmount(renewals.stream()
                .map(RenewalRecord::getPrice)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        // 续费金额趋势：近 90 天（含今日）
        vo.setRenewalTrend(buildRenewalTrend(today));

        // 到期预警名单：在册 + 到期日不晚于今天+临到期天数（含已到期），到期日升序，至多 20 条
        vo.setExpiringList(actives.stream()
                .filter(s -> s.getExpireDate() != null && !s.getExpireDate().isAfter(nearDeadline))
                .sorted(Comparator.comparing(Student::getExpireDate))
                .limit(20)
                .map(s -> toExpiring(s, today))
                .toList());
        return vo;
    }

    /** 三档预警是否任一触发（与 StudentService.alertOnly 过滤、AlertUtil 同口径；不限次学员不看课时） */
    private boolean triggered(Student s, int lowThreshold, LocalDate nearDeadline) {
        boolean lowLesson = !s.hasUnlimitedCard() && s.getLessonCount() != null && s.getLessonCount() <= lowThreshold;
        boolean nearExpire = s.getExpireDate() != null && !s.getExpireDate().isAfter(nearDeadline);
        return lowLesson || nearExpire;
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

    /** 近 90 天（含今日）逐日续费金额合计 */
    private List<DashboardVO.AmountPoint> buildRenewalTrend(LocalDate today) {
        Map<LocalDate, BigDecimal> byDate = new HashMap<>();
        for (RenewalRecord r : renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                .ge(RenewalRecord::getRenewTime, today.minusDays(RENEWAL_TREND_DAYS - 1L).atStartOfDay())
                .lt(RenewalRecord::getRenewTime, AlertUtil.tomorrowStart()))) {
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

    private DashboardVO.ExpiringItem toExpiring(Student s, LocalDate today) {
        DashboardVO.ExpiringItem item = new DashboardVO.ExpiringItem();
        item.setStudentId(s.getId());
        item.setName(s.getName());
        item.setProject(s.getProject());
        item.setLessonCount(s.getLessonCount());
        item.setUnlimited(s.hasUnlimitedCard());
        item.setExpireDate(s.getExpireDate() == null ? null : s.getExpireDate().toString());
        // 负数 = 已到期 |daysLeft| 天（前端 Tag 展示用）
        item.setDaysLeft(s.getExpireDate() == null ? 0
                : (int) ChronoUnit.DAYS.between(today, s.getExpireDate()));
        return item;
    }

    /**
     * 本月续费详情（v1.3.0，工作台第 4 张卡点击进入）：折线图（本月逐日 + 近 90 天）+ 当月续费学员明细。
     * 仅管理侧（超管/分馆长）可用。
     */
    public MonthRenewalOverviewVO monthRenewals(LoginUser op) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可查看本月续费明细");
        }
        LocalDate today = LocalDate.now();
        LocalDate monthFirst = today.withDayOfMonth(1);
        LocalDateTime monthStart = monthFirst.atStartOfDay();
        List<RenewalRecord> renewals = renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                .ge(RenewalRecord::getRenewTime, monthStart)
                .lt(RenewalRecord::getRenewTime, monthStart.plusMonths(1))
                .orderByDesc(RenewalRecord::getRenewTime)
                .orderByDesc(RenewalRecord::getId));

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
        List<DashboardVO.AmountPoint> monthDaily = new ArrayList<>();
        for (LocalDate d = monthFirst; !d.isAfter(today); d = d.plusDays(1)) {
            monthDaily.add(new DashboardVO.AmountPoint(d.toString(), monthByDate.getOrDefault(d, BigDecimal.ZERO)));
        }

        List<Long> studentIds = renewals.stream().map(RenewalRecord::getStudentId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Student> students = studentIds.isEmpty() ? Collections.emptyMap()
                : studentMapper.selectBatchIds(studentIds).stream()
                        .collect(Collectors.toMap(Student::getId, s -> s, (a, b) -> a));
        List<Long> coachIds = students.values().stream().map(Student::getCoachId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> coachNames = coachIds.isEmpty() ? Collections.emptyMap()
                : coachMapper.selectBatchIds(coachIds).stream()
                        .collect(Collectors.toMap(Coach::getId, Coach::getName, (a, b) -> a));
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
            item.setCoachName(st == null || st.getCoachId() == null ? null : coachNames.get(st.getCoachId()));
            boolean isUnlimited = r.getUnlimited() != null
                    ? r.getUnlimited() == 1
                    : (st != null && st.hasUnlimitedCard());
            item.setUnlimited(isUnlimited);
            item.setPrice(r.getPrice() == null ? BigDecimal.ZERO : r.getPrice());
            item.setLessonCount(r.getLessonCount() == null ? 0 : r.getLessonCount());
            item.setExpireDate(r.getExpireDate() == null ? null : r.getExpireDate().toString());
            item.setRemark(r.getRemark() == null ? "" : r.getRemark());
            item.setOperatorName(r.getOperatorId() == null ? null : opNames.get(r.getOperatorId()));
            item.setRenewTime(r.getRenewTime());
            return item;
        }).toList();

        MonthRenewalOverviewVO vo = new MonthRenewalOverviewVO();
        vo.setMonth(today.format(DateTimeFormatter.ofPattern("yyyy-MM")));
        vo.setTotalAmount(totalAmount);
        vo.setRenewalCount(renewals.size());
        vo.setStudentCount(studentIds.size());
        vo.setMonthDailyTrend(monthDaily);
        vo.setRenewalTrend(buildRenewalTrend(today));
        vo.setRecords(rows);
        return vo;
    }
}
