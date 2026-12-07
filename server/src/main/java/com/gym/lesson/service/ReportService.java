package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.RenewalRecordMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.ActiveStudentVO;
import com.gym.lesson.vo.ConsumptionReportVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.RenewalReportVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.Collator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 经营汇总报表（PRD 4.9 FR-10）：消课汇总（时间段 × 项目/教练）、续费汇总（按月）、学员活跃度。
 * 口径与明细一致：消课人次 = 签到次数（记录条数，一人一次消多节仍计 1 人次），
 * 消课总课时 = consumption_record.lesson_count 求和；聚合在 Java 侧完成（MySQL 与 H2 测试库行为一致）。
 * 仅管理侧（分馆长/超管）可用。
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final String NO_COACH = "未指定教练";
    private static final String NO_PROJECT = "未指定项目";
    private static final Collator NAME_COLLATOR = Collator.getInstance(Locale.CHINA);

    private final ConsumptionService consumptionService;
    private final RenewalRecordMapper renewalMapper;
    private final StudentMapper studentMapper;
    private final CoachMapper coachMapper;

    /** 消课汇总：groupBy = project（按项目）或 coach（按教练） */
    public List<ConsumptionReportVO> consumption(LocalDate start, LocalDate end, String groupBy, LoginUser op) {
        assertManager(op);
        assertRange(start, end);
        boolean byCoach = "coach".equals(groupBy);
        Map<String, int[]> buckets = new LinkedHashMap<>(); // [人次, 课时]
        for (ConsumptionVO r : recordsBetween(start, end, op)) {
            String key = byCoach
                    ? (r.getCoachName() == null || r.getCoachName().isBlank() ? NO_COACH : r.getCoachName())
                    : (r.getProject() == null || r.getProject().isBlank() ? NO_PROJECT : r.getProject());
            int[] acc = buckets.computeIfAbsent(key, k -> new int[2]);
            acc[0] += 1;
            acc[1] += r.getLessonCount() == null ? 1 : r.getLessonCount();
        }
        return buckets.entrySet().stream()
                .map(e -> {
                    ConsumptionReportVO v = new ConsumptionReportVO();
                    v.setDimension(e.getKey());
                    v.setCount(e.getValue()[0]);
                    v.setLessonTotal(e.getValue()[1]);
                    return v;
                })
                // 课时多的在前；同课时按维度名排序，保证每次查询顺序稳定
                .sorted(Comparator.comparingInt(ConsumptionReportVO::getLessonTotal).reversed()
                        .thenComparing(ConsumptionReportVO::getDimension))
                .toList();
    }

    /** 续费汇总：按月（yyyy-MM）汇总笔数、金额、新增课时 */
    public List<RenewalReportVO> renewal(LocalDate start, LocalDate end, LoginUser op) {
        assertManager(op);
        assertRange(start, end);
        Map<String, List<RenewalRecord>> byMonth = new TreeMap<>();
        for (RenewalRecord r : renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                .ge(RenewalRecord::getRenewTime, start.atStartOfDay())
                .lt(RenewalRecord::getRenewTime, end.plusDays(1).atStartOfDay()))) {
            String month = r.getRenewTime().getYear() + "-"
                    + String.format("%02d", r.getRenewTime().getMonthValue());
            byMonth.computeIfAbsent(month, k -> new ArrayList<>()).add(r);
        }
        List<RenewalReportVO> rows = new ArrayList<>();
        byMonth.forEach((month, list) -> {
            RenewalReportVO v = new RenewalReportVO();
            v.setMonth(month);
            v.setCount(list.size());
            v.setAmount(list.stream()
                    .map(r -> r.getPrice() == null ? BigDecimal.ZERO : r.getPrice())
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            v.setLessonTotal(list.stream().mapToInt(r -> r.getLessonCount() == null ? 0 : r.getLessonCount()).sum());
            rows.add(v);
        });
        return rows;
    }

    /**
     * 学员活跃度：全部在册学员在区间内的签到次数与最近一次上课时间。
     * 区间内没上过课的排在最前（最需要跟进），其次按最近上课时间从早到晚。
     */
    public List<ActiveStudentVO> active(LocalDate start, LocalDate end, LoginUser op) {
        assertManager(op);
        assertRange(start, end);
        Map<Long, Integer> counts = new HashMap<>();
        Map<Long, LocalDateTime> last = new HashMap<>();
        for (ConsumptionVO r : recordsBetween(start, end, op)) {
            counts.merge(r.getStudentId(), 1, Integer::sum);
            if (r.getConsumeTime() != null) {
                last.merge(r.getStudentId(), r.getConsumeTime(),
                        (a, b) -> a.isAfter(b) ? a : b);
            }
        }
        List<Student> students = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                .eq(Student::getIsArchived, 0));
        Map<Long, String> coachNames = coachNames(students);
        return students.stream()
                .map(s -> {
                    ActiveStudentVO v = new ActiveStudentVO();
                    v.setStudentId(s.getId());
                    v.setName(s.getName());
                    v.setProject(s.getProject());
                    v.setCoachName(s.getCoachId() == null ? null : coachNames.get(s.getCoachId()));
                    v.setConsumeCount(counts.getOrDefault(s.getId(), 0));
                    v.setLastConsumeTime(last.get(s.getId()));
                    return v;
                })
                .sorted(Comparator.comparing(ActiveStudentVO::getLastConsumeTime,
                                Comparator.nullsFirst(Comparator.<LocalDateTime>naturalOrder()))
                        .thenComparing(ActiveStudentVO::getName, NAME_COLLATOR))
                .toList();
    }

    private List<ConsumptionVO> recordsBetween(LocalDate start, LocalDate end, LoginUser op) {
        RecordQueryDTO q = new RecordQueryDTO();
        q.setStart(start);
        q.setEnd(end);
        // listForExport 不分页、并按数据范围约束（管理侧=全馆）
        return consumptionService.listForExport(q, op);
    }

    private void assertManager(LoginUser op) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可查看经营汇总");
        }
    }

    private void assertRange(LocalDate start, LocalDate end) {
        if (start == null || end == null) {
            throw BusinessException.bad("请选择查询的起止日期");
        }
        if (end.isBefore(start)) {
            throw BusinessException.bad("截止日期不能早于起始日期");
        }
    }

    /** 教练档案 ID → 姓名；没有分配教练的学员用 null 键查，不能返回不可变的 Map.of()（查 null 会抛 NPE） */
    private Map<Long, String> coachNames(List<Student> students) {
        List<Long> ids = students.stream()
                .map(Student::getCoachId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        return coachMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(c -> c.getId(), c -> c.getName(), (a, b) -> a));
    }
}
