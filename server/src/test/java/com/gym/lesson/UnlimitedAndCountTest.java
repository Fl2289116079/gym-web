package com.gym.lesson;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.AdjustDTO;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.dto.StudentUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.DashboardService;
import com.gym.lesson.service.PointService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.ConsumeResultVO;
import com.gym.lesson.vo.DashboardVO;
import com.gym.lesson.vo.PrecheckItemVO;
import com.gym.lesson.vo.RenewResultVO;
import com.gym.lesson.vo.StudentVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 不限次卡与「本次消课数」（v1.2.0，PRD 4.3 字段表 / 4.7.1 / 统一更改处）：
 * - 不限次学员签到不扣课时、照常获得每日上课积分，记录里课时相关值为 0；
 * - 一人一次消多节只写一条记录，「消课人次」按签到次数计而不是按课时数；
 * - 课时不足（按本次消课数）整批回滚；不限次学员续费只延长有效期、不可课时调整、不触发「课时少」。
 */
class UnlimitedAndCountTest extends ServiceTestBase {

    @Autowired
    private ConsumptionService consumptionService;
    @Autowired
    private StudentService studentService;
    @Autowired
    private DashboardService dashboardService;
    @Autowired
    private PointService pointService;

    private BatchConsumeDTO.ConsumeItem item(Long studentId, int count) {
        BatchConsumeDTO.ConsumeItem it = new BatchConsumeDTO.ConsumeItem();
        it.setStudentId(studentId);
        it.setCount(BigDecimal.valueOf(count));
        return it;
    }

    private BatchConsumeDTO dtoOf(BatchConsumeDTO.ConsumeItem... items) {
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setItems(List.of(items));
        return dto;
    }

    @Test
    void unlimitedStudentSignsWithoutDeductingLessons() {
        Student u = insertUnlimitedStudent("半年卡学员", null);

        List<ConsumeResultVO> first = consumptionService.consumeBatch(dtoOf(item(u.getId(), 1)), manager());
        assertTrue(first.get(0).getUnlimited(), "结果应标明是不限次签到");
        assertLessons(0, first.get(0).getCount(), "不限次签到不扣课时");
        assertLessons(0, first.get(0).getBefore());
        assertLessons(0, first.get(0).getAfter());
        assertEquals(PointService.DAILY_REWARD, first.get(0).getPointDelta(), "签到同样发放每日上课积分");

        Student after = studentMapper.selectById(u.getId());
        assertTrue(after.hasUnlimitedCard());
        assertLessons(0, after.getLessonCount(), "不限次学员课时余额保持 0");
        ConsumptionRecord record = consumptionMapper.selectList(null).get(0);
        assertLessons(0, record.getLessonCount());
        assertLessons(0, record.getBeforeCount());
        assertLessons(0, record.getAfterCount());

        // 同一天再次签到：照常签到、不重复发积分
        List<ConsumeResultVO> second = consumptionService.consumeBatch(dtoOf(item(u.getId(), 1)), manager());
        assertEquals(0, second.get(0).getPointDelta());
        assertEquals(2, consumptionMapper.selectCount(null));
        assertEquals(PointService.DAILY_REWARD, pointService.pageLogs(u.getId(), new com.gym.lesson.common.PageParam(), manager()).getList().get(0).getAfterCount());

        // 预检：不限次学员即使课时余额为 0 也满足消课条件
        PrecheckItemVO p = consumptionService.precheck(List.of(u.getId()), manager()).get(0);
        assertTrue(p.getUnlimited());
        assertTrue(p.getSufficient());
    }

    @Test
    void personTimesCountSignInsNotLessons() {
        Student a = insertStudent("一次消两节学员", 10, null);

        List<ConsumeResultVO> r = consumptionService.consumeBatch(dtoOf(item(a.getId(), 2)), manager());

        assertLessons(2, r.get(0).getCount());
        assertLessons(10, r.get(0).getBefore());
        assertLessons(8, r.get(0).getAfter());
        assertLessons(8, studentMapper.selectById(a.getId()).getLessonCount());

        // 一条记录 = 一次签到；一人一次消 2 节只算 1 人次
        List<ConsumptionRecord> records = consumptionMapper.selectList(null);
        assertEquals(1, records.size(), "一次签到只写一条记录");
        assertLessons(2, records.get(0).getLessonCount());
        assertLessons(10, records.get(0).getBeforeCount());
        assertLessons(8, records.get(0).getAfterCount());
        assertEquals(1L, consumptionService.todayCount(manager()));
        DashboardVO dash = dashboardService.summary(manager());
        assertEquals(1L, dash.getTodayConsumption(), "工作台「今日消课人次」应为 1，不是 2");
        assertEquals(1, dash.getTrend().get(dash.getTrend().size() - 1).getCount());
    }

    @Test
    void insufficientWithCountsRollsBackWholeBatch() {
        Student a = insertStudent("课时够学员", 5, null);
        Student b = insertStudent("课时不够学员", 2, null);

        BusinessException ex = assertThrows(BusinessException.class, () -> consumptionService.consumeBatch(
                dtoOf(item(a.getId(), 3), item(b.getId(), 3)), manager()));

        assertTrue(ex.getMessage().contains("课时不够学员"), "提示应点名课时不足的学员");
        assertTrue(ex.getMessage().contains("剩余 2"), "提示应带剩余课时，便于改本次消课数");
        assertLessons(5, studentMapper.selectById(a.getId()).getLessonCount(), "整批回滚，课时够的学员也不扣");
        assertEquals(0, consumptionMapper.selectCount(null));
        assertEquals(0, pointLogMapper.selectCount(null), "回滚时不发放积分");

        // 课时恰好等于本次消课数：允许
        consumptionService.consumeBatch(dtoOf(item(b.getId(), 2)), manager());
        assertLessons(0, studentMapper.selectById(b.getId()).getLessonCount());
    }

    @Test
    void countMustBeOneToNinetyNine() {
        Student a = insertStudent("数量校验学员", 10, null);
        assertThrows(BusinessException.class, () -> consumptionService.consumeBatch(dtoOf(item(a.getId(), 0)), manager()));
        assertThrows(BusinessException.class, () -> consumptionService.consumeBatch(dtoOf(item(a.getId(), 100)), manager()));
        assertLessons(10, studentMapper.selectById(a.getId()).getLessonCount());
    }

    @Test
    void unlimitedRenewOnlyExtendsExpiry() {
        Student u = insertUnlimitedStudent("续费不限次学员", null);
        LocalDate newExpire = LocalDate.now().plusMonths(6);

        RenewDTO dto = new RenewDTO();
        dto.setPrice(new BigDecimal("1800.00"));
        dto.setExpireDate(newExpire);
        RenewResultVO r = studentService.renew(manager(), u.getId(), dto);

        assertTrue(r.getUnlimited());
        assertLessons(0, r.getBefore());
        assertLessons(0, r.getLessonCount(), "不限次学员续费不涉及课时");
        assertEquals(newExpire.toString(), r.getExpireDate());
        Student after = studentMapper.selectById(u.getId());
        assertEquals(newExpire, after.getExpireDate());
        assertLessons(0, after.getLessonCount());
        assertLessons(0, renewalMapper.selectList(null).get(0).getLessonCount());

        // 不限次学员续费不填新到期时间 → 拦截（续费没有任何效果）
        RenewDTO noExpire = new RenewDTO();
        noExpire.setPrice(new BigDecimal("1800.00"));
        assertThrows(BusinessException.class, () -> studentService.renew(manager(), u.getId(), noExpire));

        // 普通学员续费不填课时 → 拦截
        Student n = insertStudent("普通续费学员", 5, null);
        assertThrows(BusinessException.class, () -> studentService.renew(manager(), n.getId(), noExpire));
    }

    @Test
    void unlimitedStudentCannotAdjustLessons() {
        Student u = insertUnlimitedStudent("调整不限次学员", null);
        AdjustDTO dto = new AdjustDTO();
        dto.setDelta(bd(1));
        dto.setReason("尝试调整");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> studentService.adjust(manager(), u.getId(), dto));
        assertTrue(ex.getMessage().contains("不限次"));
        assertEquals(0, adjustMapper.selectCount(null));
    }

    @Test
    void unlimitedNotFlaggedAsLowLesson() {
        Student far = insertUnlimitedStudent("远期不限次", null);
        Student near = insertUnlimitedStudent("临期不限次", null);
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, near.getId()).set(Student::getExpireDate, LocalDate.now().plusDays(3)));
        Student normal = insertStudent("课时少先", 1, null);

        StudentQueryDTO all = new StudentQueryDTO();
        StudentVO farVo = studentService.page(all, manager()).getList().stream()
                .filter(v -> v.getId().equals(far.getId())).findFirst().orElseThrow();
        assertFalse(farVo.getLowLesson(), "不限次学员课时余额为 0 也不算「课时少」");
        assertTrue(farVo.getUnlimited());

        // 「仅显示预警学员」与三档判定同口径：不限次学员只看到期时间
        StudentQueryDTO alertOnly = new StudentQueryDTO();
        alertOnly.setAlertOnly(true);
        List<String> names = studentService.page(alertOnly, manager()).getList().stream().map(StudentVO::getName).toList();
        assertFalse(names.contains("远期不限次"));
        assertTrue(names.contains("临期不限次"), "不限次学员临到期仍应预警");
        assertTrue(names.contains("课时少先"));
    }

    @Test
    void createUnlimitedStudentNeedsNoLessonCountButNeedsCoach() {
        Coach c = insertCoach("不限次教练");

        StudentUpsertDTO dto = new StudentUpsertDTO();
        dto.setName("新增不限次学员");
        dto.setParentPhone("13811110000");
        dto.setProject("跆拳道");
        dto.setUnlimited(true);
        dto.setRegistrationPrice(new BigDecimal("1800.00"));
        dto.setExpireDate(LocalDate.now().plusMonths(6));
        dto.setLessonType("1小时/次");
        dto.setCoachId(c.getId());

        Long id = studentService.create(manager(), dto);
        Student saved = studentMapper.selectById(id);
        assertTrue(saved.hasUnlimitedCard());
        assertLessons(0, saved.getLessonCount());
        assertEquals(c.getId(), saved.getCoachId());

        // 普通课时卡必须填课时数量
        StudentUpsertDTO normal = new StudentUpsertDTO();
        normal.setName("缺课时学员");
        normal.setParentPhone("13811110000");
        normal.setProject("跆拳道");
        normal.setRegistrationPrice(BigDecimal.ZERO);
        normal.setExpireDate(LocalDate.now().plusMonths(3));
        normal.setLessonType("1小时/次");
        normal.setCoachId(c.getId());
        BusinessException noCount = assertThrows(BusinessException.class,
                () -> studentService.create(manager(), normal));
        assertTrue(noCount.getMessage().contains("课时数量"));

        // 所属教练必填，且须是在职教练
        StudentUpsertDTO noCoach = new StudentUpsertDTO();
        noCoach.setName("无教练学员");
        noCoach.setParentPhone("13811110000");
        noCoach.setProject("跆拳道");
        noCoach.setLessonCount(bd(5));
        noCoach.setRegistrationPrice(BigDecimal.ZERO);
        noCoach.setExpireDate(LocalDate.now().plusMonths(3));
        noCoach.setLessonType("1小时/次");
        assertTrue(assertThrows(BusinessException.class, () -> studentService.create(manager(), noCoach))
                .getMessage().contains("所属教练"));

        Coach disabled = insertCoach("停用教练");
        coachMapper.update(null, new LambdaUpdateWrapper<Coach>()
                .eq(Coach::getId, disabled.getId()).set(Coach::getStatus, 0));
        StudentUpsertDTO disabledCoachDto = new StudentUpsertDTO();
        disabledCoachDto.setName("停教教练学员");
        disabledCoachDto.setParentPhone("13811110000");
        disabledCoachDto.setProject("跆拳道");
        disabledCoachDto.setLessonCount(bd(5));
        disabledCoachDto.setRegistrationPrice(BigDecimal.ZERO);
        disabledCoachDto.setExpireDate(LocalDate.now().plusMonths(3));
        disabledCoachDto.setLessonType("1小时/次");
        disabledCoachDto.setCoachId(disabled.getId());
        assertTrue(assertThrows(BusinessException.class, () -> studentService.create(manager(), disabledCoachDto))
                .getMessage().contains("已停用"));
    }

    @Test
    void mixedBatchOfUnlimitedAndNormalStudents() {
        Student u = insertUnlimitedStudent("混批不限次", null);
        Student n = insertStudent("混批普通", 5, null);

        List<ConsumeResultVO> r = consumptionService.consumeBatch(dtoOf(item(u.getId(), 1), item(n.getId(), 2)), manager());

        assertEquals(2, r.size());
        assertTrue(r.get(0).getUnlimited());
        assertLessons(0, r.get(0).getAfter());
        assertFalse(r.get(1).getUnlimited());
        assertLessons(3, r.get(1).getAfter());
        // 折线图口径：两类学员的签到都计入
        assertEquals(2L, dashboardService.summary(manager()).getTodayConsumption());
    }
}
