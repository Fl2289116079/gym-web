package com.gym.lesson;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.ReportService;
import com.gym.lesson.vo.ActiveStudentVO;
import com.gym.lesson.vo.ConsumptionReportVO;
import com.gym.lesson.vo.RenewalReportVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 经营汇总报表（PRD 4.9 FR-10，v1.2.0 补齐后端）：口径与明细一致——人次按签到次数、课时按本次消课数求和；
 * 续费按月汇总；活跃度覆盖全部在册学员且区间内没上课的排最前；仅管理侧可用。
 */
class ReportTest extends ServiceTestBase {

    @Autowired
    private ReportService reportService;
    @Autowired
    private ConsumptionService consumptionService;

    private LocalDate start() {
        return LocalDate.now().withDayOfMonth(1).minusMonths(1);
    }

    private LocalDate end() {
        return LocalDate.now();
    }

    @Test
    void consumptionCountsSignInsAndSumsLessons() {
        Coach c1 = insertCoach("报表甲教练");
        Coach c2 = insertCoach("报表乙教练");
        Student a = insertStudent("报表学员甲", 10, c1.getId());
        Student b = insertStudent("报表学员乙", 10, c2.getId());
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, b.getId()).set(Student::getProject, "空手道"));

        BatchConsumeDTO.ConsumeItem two = new BatchConsumeDTO.ConsumeItem();
        two.setStudentId(a.getId());
        two.setCount(bd(2));
        BatchConsumeDTO first = new BatchConsumeDTO();
        first.setItems(List.of(two));
        consumptionService.consumeBatch(first, coach(c1.getId()));              // 甲：一次签到消 2 节
        consumptionService.consumeBatch(studentIdsOf(b.getId()), coach(c2.getId())); // 乙：两次签到各 1 节
        consumptionService.consumeBatch(studentIdsOf(b.getId()), coach(c2.getId()));

        List<ConsumptionReportVO> byProject = reportService.consumption(start(), end(), "project", manager());
        assertEquals(2, byProject.size());
        // 课时同为 2：按维度名排序（码位序），空手道在前
        assertEquals("空手道", byProject.get(0).getDimension());
        assertEquals(2, byProject.get(0).getCount());
        assertLessons(2, byProject.get(0).getLessonTotal());
        assertEquals("跆拳道", byProject.get(1).getDimension());
        assertEquals(1, byProject.get(1).getCount(), "一次消 2 节只计 1 人次");
        assertLessons(2, byProject.get(1).getLessonTotal());

        List<ConsumptionReportVO> byCoach = reportService.consumption(start(), end(), "coach", manager());
        assertEquals(List.of("报表乙教练", "报表甲教练"),
                byCoach.stream().map(ConsumptionReportVO::getDimension).toList(), "课时相同时按维度名排序");
        assertEquals(2, byCoach.get(0).getCount());
        assertLessons(2, byCoach.get(1).getLessonTotal());
    }

    private BatchConsumeDTO studentIdsOf(Long id) {
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(id));
        return dto;
    }

    @Test
    void renewalGroupedByMonth() {
        Student s = insertStudent("续费报表学员", 10, null);
        LocalDateTime thisMonth = LocalDate.now().withDayOfMonth(5).atTime(10, 0);
        LocalDateTime lastMonth = thisMonth.minusMonths(1);
        insertRenewal(s.getId(), new BigDecimal("1500.00"), 10, thisMonth);
        insertRenewal(s.getId(), new BigDecimal("800.00"), 5, lastMonth);
        insertRenewal(s.getId(), new BigDecimal("200.00"), 0, lastMonth.plusDays(1));

        List<RenewalReportVO> rows = reportService.renewal(start(), end(), manager());

        assertEquals(2, rows.size(), "两个月各一行，按月份升序");
        assertEquals(lastMonth.getYear() + "-" + String.format("%02d", lastMonth.getMonthValue()), rows.get(0).getMonth());
        assertEquals(2, rows.get(0).getCount());
        assertEquals(0, new BigDecimal("1000.00").compareTo(rows.get(0).getAmount()));
        assertLessons(5, rows.get(0).getLessonTotal());
        assertEquals(1, rows.get(1).getCount());
        assertEquals(0, new BigDecimal("1500.00").compareTo(rows.get(1).getAmount()));
    }

    @Test
    void activeListsAllStudentsLapsedFirst() {
        Student active = insertStudent("活跃学员", 10, null);
        Student lapsed = insertStudent("流失学员", 10, null);
        insertRecord(active.getId(), 10, 9);

        List<ActiveStudentVO> rows = reportService.active(start(), end(), manager());

        assertEquals(2, rows.size(), "区间内没上过课的学员也要列出，才能识别流失");
        assertEquals("流失学员", rows.get(0).getName(), "最近一次上课为空的排最前");
        assertEquals(0, rows.get(0).getConsumeCount());
        assertNull(rows.get(0).getLastConsumeTime());
        assertEquals("活跃学员", rows.get(1).getName());
        assertEquals(1, rows.get(1).getConsumeCount());
        assertNotNull(rows.get(1).getLastConsumeTime());
    }

    @Test
    void onlyManagerAllowed() {
        assertEquals(403, assertThrows(BusinessException.class,
                () -> reportService.consumption(start(), end(), "project", coach(1L))).getCode());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> reportService.active(start(), end(), studentUser(1L))).getCode());
        // 起止日期颠倒 → 业务错误
        assertThrows(BusinessException.class,
                () -> reportService.renewal(end(), start(), manager()));
    }

    private void insertRenewal(Long studentId, BigDecimal price, int lessons, LocalDateTime time) {
        RenewalRecord r = new RenewalRecord();
        r.setStudentId(studentId);
        r.setPrice(price);
        r.setLessonCount(BigDecimal.valueOf(lessons));
        r.setOperatorId(999L);
        r.setRenewTime(time);
        renewalMapper.insert(r);
    }
}
