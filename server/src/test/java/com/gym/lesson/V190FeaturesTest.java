package com.gym.lesson;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.AdjustDTO;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.DictService;
import com.gym.lesson.service.ScheduleAutoSignService;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.ConsumeResultVO;
import com.gym.lesson.vo.StudentLeaveResultVO;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v1.9.0（V9.0 需求文档）：课时按上课小时计——
 * ① 自动签到按排课时长扣课时（2 小时扣 2、1 小时扣 1、1.5 小时扣 1.5，半小时一档）；
 * ② 手动消课支持 0.5 步进（1、1.5、2、2.5…），余额与留痕全链路小数；调整/续费同样支持 0.5 步进；
 * ④ 消课签到处可直接给学员记当天请假（复用教练补记请假的退回口径）；
 * 附：课时类型字典含「2小时/次」。
 */
class V190FeaturesTest extends ServiceTestBase {

    @Autowired
    private ConsumptionService consumptionService;
    @Autowired
    private ScheduleAutoSignService autoSignService;
    @Autowired
    private ScheduleBookingService bookingService;
    @Autowired
    private StudentService studentService;
    @Autowired
    private DictService dictService;

    /** 把班级生效期收窄到只此一天，自动签到只处理这一节（不随运行时间浮动） */
    private ScheduleClass onlyThisDay(ScheduleClass c, LocalDate d) {
        classMapper.update(null, new LambdaUpdateWrapper<ScheduleClass>()
                .eq(ScheduleClass::getId, c.getId())
                .set(ScheduleClass::getValidFrom, d)
                .set(ScheduleClass::getValidUntil, d));
        return c;
    }

    /** ① 1.5 小时的课（上周同一这天 18:00–19:30，已下课）自动签到扣 1.5 节，课时不足的不扣 */
    @Test
    void autoSignDeductsByClassDuration() {
        Coach me = insertCoach("时长教练");
        Student ok = insertStudent("时长学员", 10, me.getId());
        Student poor = insertStudent("课时不足学员", 1, me.getId());
        LocalDate d = LocalDate.now().minusWeeks(1);
        ScheduleClass c = onlyThisDay(insertClass(me, d, "18:00", "19:30", ok.getId(), poor.getId()), d);

        assertEquals(1, autoSignService.signDueLessons());
        assertLessons("8.5", studentMapper.selectById(ok.getId()).getLessonCount(), "1.5 小时的课扣 1.5 节");
        assertLessons(1, studentMapper.selectById(poor.getId()).getLessonCount(), "剩 1 节不够扣 1.5，不扣");
        ConsumptionRecord r = consumptionMapper.selectOne(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, ok.getId()));
        assertEquals(ConsumptionRecord.SOURCE_AUTO, r.getSource());
        assertEquals(0, new BigDecimal("1.5").compareTo(r.getLessonCount()), "记录的本次消课数=1.5");
        assertEquals(0, new BigDecimal("10.0").compareTo(r.getBeforeCount()));
        assertEquals(0, new BigDecimal("8.5").compareTo(r.getAfterCount()));

        // 再跑一遍不重复扣
        assertEquals(0, autoSignService.signDueLessons());
        assertLessons("8.5", studentMapper.selectById(ok.getId()).getLessonCount());
    }

    /** ① 2 小时的课扣 2 节、1 小时的课扣 1 节 */
    @Test
    void autoSignDeductsTwoHoursAndOneHour() {
        Coach me = insertCoach("档位教练");
        Student two = insertStudent("两小时学员", 10, me.getId());
        Student one = insertStudent("一小时学员", 10, me.getId());
        LocalDate d = LocalDate.now().minusWeeks(1);
        onlyThisDay(insertClass(me, d, "18:00", "20:00", two.getId()), d);
        onlyThisDay(insertClass(me, d, "20:00", "21:00", one.getId()), d);

        assertEquals(2, autoSignService.signDueLessons());
        assertLessons(8, studentMapper.selectById(two.getId()).getLessonCount(), "2 小时扣 2 节");
        assertLessons(9, studentMapper.selectById(one.getId()).getLessonCount(), "1 小时扣 1 节");
    }

    /** ② 手动消课 0.5 步进：消 1.5 剩 8.5；非 0.5 步进（1.3）与超过余额（0.5 剩余消 1）被拒 */
    @Test
    void batchConsumeSupportsHalfSteps() {
        Coach me = insertCoach("消课教练");
        Student s = insertStudent("消课学员", 10, me.getId());

        BatchConsumeDTO dto = new BatchConsumeDTO();
        BatchConsumeDTO.ConsumeItem item = new BatchConsumeDTO.ConsumeItem();
        item.setStudentId(s.getId());
        item.setCount(new BigDecimal("1.5"));
        dto.setItems(List.of(item));
        List<ConsumeResultVO> results = consumptionService.consumeBatch(dto, manager());
        assertLessons("8.5", studentMapper.selectById(s.getId()).getLessonCount(), "手动消 1.5 节");
        assertEquals(0, new BigDecimal("1.5").compareTo(results.get(0).getCount()));
        assertEquals(0, new BigDecimal("8.5").compareTo(results.get(0).getAfter()));

        BatchConsumeDTO bad = new BatchConsumeDTO();
        BatchConsumeDTO.ConsumeItem odd = new BatchConsumeDTO.ConsumeItem();
        odd.setStudentId(s.getId());
        odd.setCount(new BigDecimal("1.3"));
        bad.setItems(List.of(odd));
        assertTrue(assertThrows(BusinessException.class, () -> consumptionService.consumeBatch(bad, manager()))
                .getMessage().contains("0.5"), "消课数须为 0.5 的整数倍");

        Student half = insertStudent("半节学员", 1, me.getId());
        BatchConsumeDTO over = new BatchConsumeDTO();
        BatchConsumeDTO.ConsumeItem overItem = new BatchConsumeDTO.ConsumeItem();
        overItem.setStudentId(half.getId());
        overItem.setCount(new BigDecimal("1.5"));
        over.setItems(List.of(overItem));
        assertTrue(assertThrows(BusinessException.class, () -> consumptionService.consumeBatch(over, manager()))
                .getMessage().contains("课时不足"), "剩 1 节消 1.5 节按不足拦截");
        assertLessons(1, studentMapper.selectById(half.getId()).getLessonCount(), "整批回滚不扣减");
    }

    /** ② 续费与课时调整支持 0.5 步进（教练调整仍限 +1 以内） */
    @Test
    void renewAndAdjustSupportHalfSteps() {
        Coach me = insertCoach("调整教练");
        Student s = insertStudent("小数学员", 10, me.getId());

        RenewDTO renew = new RenewDTO();
        renew.setPrice(new BigDecimal("500.00"));
        renew.setLessonCount(new BigDecimal("2.5"));
        studentService.renew(manager(), s.getId(), renew);
        assertLessons("12.5", studentMapper.selectById(s.getId()).getLessonCount(), "续费 +2.5");

        AdjustDTO adjust = new AdjustDTO();
        adjust.setDelta(new BigDecimal("-1.5"));
        adjust.setReason("私教补课多记了");
        studentService.adjust(manager(), s.getId(), adjust);
        assertLessons("11.0", studentMapper.selectById(s.getId()).getLessonCount(), "调整 -1.5");

        AdjustDTO coachBig = new AdjustDTO();
        coachBig.setDelta(new BigDecimal("1.5"));
        coachBig.setReason("超权限");
        assertTrue(assertThrows(BusinessException.class,
                () -> studentService.adjust(coach(me.getId()), s.getId(), coachBig))
                .getMessage().contains("上限"), "教练调整仍限 +1，小数也不例外");

        AdjustDTO coachOk = new AdjustDTO();
        coachOk.setDelta(new BigDecimal("0.5"));
        coachOk.setReason("补半节");
        studentService.adjust(coach(me.getId()), s.getId(), coachOk);
        assertLessons("11.5", studentMapper.selectById(s.getId()).getLessonCount(), "教练 +0.5 允许");
    }

    /** ④ 消课签到处记请假：已被自动签到的学员退课时/积分/删记录，名单记请假；今天没课的学员报错 */
    @Test
    void leaveTodayFromConsumePage() {
        // 凌晨 0:30 前跑不了：今天这节 00:01–00:02 的课须已下课才会被自动签到
        Assumptions.assumeTrue(LocalTime.now().isAfter(LocalTime.of(0, 30)), "凌晨 0:30 前跑不了这个用例");
        Coach me = insertCoach("签到页教练");
        Student s = insertStudent("签到页学员", 10, me.getId());
        LocalDate today = LocalDate.now();
        ScheduleClass c = onlyThisDay(insertClass(me, today, "00:01", "00:02", s.getId()), today);
        assertEquals(1, autoSignService.signDueLessons());
        assertLessons("9.5", studentMapper.selectById(s.getId()).getLessonCount(), "1 分钟的课按最低档扣 0.5");
        assertEquals(300, studentMapper.selectById(s.getId()).getPointCount(), "当日积分已发");

        StudentLeaveResultVO vo = bookingService.leaveStudentToday(manager(), s.getId(), "没来上课");
        assertEquals(1, vo.getHandled().size(), "今天的课已记请假" + (vo.getSkipped().isEmpty() ? "" : "，skipped=" + vo.getSkipped()));
        assertTrue(vo.getSkipped().isEmpty());
        assertLessons(10, studentMapper.selectById(s.getId()).getLessonCount(), "请假退回课时");
        assertEquals(0, studentMapper.selectById(s.getId()).getPointCount(), "当日积分扣回");
        assertEquals(0, consumptionMapper.selectCount(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId())), "消课记录删除");
        // 已下课处理的课次：名单行改记请假（ScheduleLeave 行只在「未下课」路径写入）
        assertEquals(ScheduleLessonStudent.STATUS_LEAVE, lessonStudentMapper.selectOne(
                new LambdaQueryWrapper<ScheduleLessonStudent>()
                        .eq(ScheduleLessonStudent::getClassId, c.getId())
                        .eq(ScheduleLessonStudent::getStudentId, s.getId())
                        .eq(ScheduleLessonStudent::getLessonDate, today)).getStatus());

        // 再记一次：已请过假进 skipped，不抛错
        StudentLeaveResultVO again = bookingService.leaveStudentToday(manager(), s.getId(), "");
        assertTrue(again.getHandled().isEmpty());
        assertEquals(1, again.getSkipped().size());

        // 今天没课的学员（含明天才开课的班）：报错不产生数据
        Student idle = insertStudent("没课学员", 10, me.getId());
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.leaveStudentToday(manager(), idle.getId(), ""))
                .getMessage().contains("没有课程安排"));
        Student future = insertStudent("明天才有课的学员", 10, me.getId());
        insertClass(me, LocalDate.now().plusDays(1), "10:00", "11:00", future.getId());
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.leaveStudentToday(manager(), future.getId(), ""))
                .getMessage().contains("没有课程安排"), "生效日期还没到的班今天没有课");

        // 教练只能给自己带的学员记请假
        Coach other = insertCoach("别的教练");
        Student notMine = insertStudent("别人学员", 10, other.getId());
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.leaveStudentToday(coach(me.getId()), notMine.getId(), ""))
                .getMessage().contains("不由您负责"));
    }

    /** 附：课时类型字典含「2小时/次」（新增学员处可选 2 课时/次） */
    @Test
    void lessonTypeDictHasTwoHours() {
        assertTrue(dictService.list("LESSON_TYPE").stream()
                .anyMatch(d -> "2小时/次".equals(d.getLabel())), "字典应有 2小时/次");
    }
}
