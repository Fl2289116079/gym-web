package com.gym.lesson;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.LeaveDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Notification;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.ScheduleAutoSignService;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.vo.ClassRosterVO;
import com.gym.lesson.vo.ConsumeResultVO;
import com.gym.lesson.vo.MeCourseVO;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * v1.10.0（V1.10.0 需求文档）：请假与消课的冲突处理与提示——
 * ① 学员请假除任课教练外，分馆长端也收到站内提示；
 * ② 消课记录页可对自动签到产生的记录直接补记请假（退回当时扣的课时与积分）；
 * ③ 学员端当天的课当天内都可以请假（自动签到处理完的除外，走补记）；
 * ④ 请假的学员教练又手动消了课——以消课为准：积分照常发放、名单与学员端改回正常上课、
 *   下课后的自动签到不再重复扣课时。
 *
 * 涉及「今天的课」的用例沿用 V190 的做法：插一节 00:01–00:02 的课并假设当前时间已过 00:30
 * （课已上完、自动签到还没跑，由用例手动触发），避免随运行时间浮动。
 */
class V1100FeaturesTest extends ServiceTestBase {

    @Autowired
    private ConsumptionService consumptionService;
    @Autowired
    private ScheduleAutoSignService autoSignService;
    @Autowired
    private ScheduleBookingService bookingService;
    @Autowired
    private ScheduleService scheduleService;

    /** 馆长账号手机号序号：sys_user.username 有唯一约束 */
    private final AtomicInteger adminSeq = new AtomicInteger();

    /** 把班级生效期收窄到只此一天，自动签到只处理这一节 */
    private ScheduleClass onlyThisDay(ScheduleClass c, LocalDate d) {
        classMapper.update(null, new LambdaUpdateWrapper<ScheduleClass>()
                .eq(ScheduleClass::getId, c.getId())
                .set(ScheduleClass::getValidFrom, d)
                .set(ScheduleClass::getValidUntil, d));
        return c;
    }

    /** 直插一个本馆分馆长账号（收学员请假提示用） */
    private SysUser insertBranchAdmin() {
        SysUser u = new SysUser();
        u.setBranchId(1L);
        u.setUsername("1390" + String.format("%08d", adminSeq.incrementAndGet()));
        u.setPassword("x");
        u.setRealName("分馆长" + adminSeq.get());
        u.setRole(RoleConst.BRANCH_ADMIN);
        u.setStatus(1);
        u.setIsDeleted(0);
        userMapper.insert(u);
        return u;
    }

    /** 给一名学员手动消 count 节 */
    private void consumeOne(Long studentId, String count) {
        BatchConsumeDTO dto = new BatchConsumeDTO();
        BatchConsumeDTO.ConsumeItem item = new BatchConsumeDTO.ConsumeItem();
        item.setStudentId(studentId);
        item.setCount(new BigDecimal(count));
        dto.setItems(List.of(item));
        List<ConsumeResultVO> results = consumptionService.consumeBatch(dto, manager());
        assertEquals(1, results.size());
    }

    private void leaveToday(Long classId, Long studentId, String reason) {
        LeaveDTO dto = new LeaveDTO();
        dto.setClassId(classId);
        dto.setDate(LocalDate.now());
        dto.setReason(reason);
        bookingService.leave(studentUser(studentId), dto);
    }

    private ScheduleLessonStudent rowOf(Long classId, Long studentId, LocalDate d) {
        return lessonStudentMapper.selectOne(new LambdaQueryWrapper<ScheduleLessonStudent>()
                .eq(ScheduleLessonStudent::getClassId, classId)
                .eq(ScheduleLessonStudent::getStudentId, studentId)
                .eq(ScheduleLessonStudent::getLessonDate, d)
                .last("LIMIT 1"));
    }

    /** ① 学员请假分馆长收到提示；③ 上课时间已过的当天课仍可请假（当天内不限时段） */
    @Test
    void studentLeaveNotifiesBranchAdminsAndWorksAllDay() {
        Assumptions.assumeTrue(LocalTime.now().isAfter(LocalTime.of(0, 30)), "凌晨 0:30 前跑不了这个用例");
        Coach me = insertCoach("提示教练");
        Student s = insertStudent("提示学员", 10, me.getId());
        SysUser admin = insertBranchAdmin();
        LocalDate today = LocalDate.now();
        ScheduleClass c = onlyThisDay(insertClass(me, today, "00:01", "00:02", s.getId()), today);

        // 上课时间（00:01）已过仍能请——当天内不限时段（旧规则须提前 1 小时，此处早已过截止）
        leaveToday(c.getId(), s.getId(), "当天临时有事");
        assertEquals(1, leaveMapper.selectCount(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getClassId, c.getId())
                .eq(ScheduleLeave::getStudentId, s.getId())
                .eq(ScheduleLeave::getLessonDate, today)
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)), "待处理的请假已记上");

        assertTrue(notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, admin.getId())
                .eq(Notification::getType, Notification.TYPE_LEAVE)) > 0, "馆长端收到学员请假提示");

        // 学员端在这节课处理完之前显示「已请假」
        MeCourseVO v = scheduleService.upcomingOfStudent(s, 7).get(0);
        assertEquals(ScheduleLessonStudent.STATUS_LEAVE, v.getStatus());
        assertFalse(v.isCanLeave(), "已请假的课不再提供请假按钮");
    }

    /** ③ 已被自动签到处理的课次，学员端请假被拒，须走教练 / 馆长补记 */
    @Test
    void processedLessonRejectsStudentLeave() {
        Assumptions.assumeTrue(LocalTime.now().isAfter(LocalTime.of(0, 30)), "凌晨 0:30 前跑不了这个用例");
        Coach me = insertCoach("截止教练");
        Student s = insertStudent("截止学员", 10, me.getId());
        LocalDate today = LocalDate.now();
        ScheduleClass c = onlyThisDay(insertClass(me, today, "00:01", "00:02", s.getId()), today);
        assertEquals(1, autoSignService.signDueLessons());

        BusinessException e = assertThrows(BusinessException.class, () -> leaveToday(c.getId(), s.getId(), ""));
        assertTrue(e.getMessage().contains("已经结束签到"), "处理完的课次不能再请，实际：" + e.getMessage());
    }

    /** ② 消课记录页补记请假：退回课时与积分、删记录、名单记请假；手动记录 / 越权 / 重复被拒 */
    @Test
    void recordLeaveRefundsLessonsAndPoints() {
        Coach me = insertCoach("退回教练");
        Student s = insertStudent("退回学员", 10, me.getId());
        LocalDate d = LocalDate.now().minusWeeks(1);
        ScheduleClass c = onlyThisDay(insertClass(me, d, "18:00", "19:30", s.getId()), d);
        assertEquals(1, autoSignService.signDueLessons());
        assertLessons("8.5", studentMapper.selectById(s.getId()).getLessonCount(), "1.5 小时的课扣 1.5 节");
        ConsumptionRecord r = consumptionMapper.selectOne(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId()));

        String msg = bookingService.leaveByRecord(manager(), r.getId(), "没来上课");
        assertTrue(msg.contains("退回"), "提示退回结果：" + msg);
        assertTrue(msg.contains("1.5"), "退回 1.5 节课时：" + msg);
        assertTrue(msg.contains("300"), "退回 300 积分：" + msg);
        assertLessons(10, studentMapper.selectById(s.getId()).getLessonCount(), "课时退回");
        assertEquals(0, studentMapper.selectById(s.getId()).getPointCount(), "当日积分退回");
        assertEquals(0, consumptionMapper.selectCount(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId())), "该条消课记录已删除");
        assertEquals(ScheduleLessonStudent.STATUS_LEAVE, rowOf(c.getId(), s.getId(), d).getStatus(), "名单改记请假");

        // 记录已删，再补一次报不存在
        assertTrue(assertThrows(BusinessException.class, () -> bookingService.leaveByRecord(manager(), r.getId(), ""))
                .getMessage().contains("不存在"));

        // 手动消课的记录（无课次关联）不能在此补记
        ConsumptionRecord manual = insertRecord(s.getId(), 9, 8);
        assertTrue(assertThrows(BusinessException.class, () -> bookingService.leaveByRecord(manager(), manual.getId(), ""))
                .getMessage().contains("不是自动签到"));

        // 教练只能对自己所带的学员补记
        Coach other = insertCoach("别人教练");
        Student notMine = insertStudent("别人学员甲", 10, other.getId());
        ConsumptionRecord foreign = insertRecord(notMine.getId(), 9, 8);
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.leaveByRecord(coach(me.getId()), foreign.getId(), ""))
                .getMessage().contains("不由您负责"), "数据范围拦截");
    }

    /** ④ 请假（未处理）后教练手动消课：以消课为准，自动签到不再重复扣课时，学员端显示正常上课 */
    @Test
    void manualConsumeOverridesPendingLeave() {
        Assumptions.assumeTrue(LocalTime.now().isAfter(LocalTime.of(0, 30)), "凌晨 0:30 前跑不了这个用例");
        Coach me = insertCoach("覆盖教练");
        Student s = insertStudent("覆盖学员", 10, me.getId());
        LocalDate today = LocalDate.now();
        ScheduleClass c = onlyThisDay(insertClass(me, today, "00:01", "00:02", s.getId()), today);

        // 课还没被自动签到处理，学员端当天内可请假
        MeCourseVO before = scheduleService.upcomingOfStudent(s, 7).get(0);
        assertTrue(before.isCanLeave(), "当天的课当天内都可请假（上课时间已过仍可请）");
        leaveToday(c.getId(), s.getId(), "请假了");

        // 教练手动消 1 节：以消课为准
        consumeOne(s.getId(), "1");
        assertLessons(9, studentMapper.selectById(s.getId()).getLessonCount(), "手动消 1 节");
        assertEquals(300, studentMapper.selectById(s.getId()).getPointCount(), "积分照常发放");

        // 学员端不再显示「已请假」，改回正常上课；已消课不再提供请假
        MeCourseVO v = scheduleService.upcomingOfStudent(s, 7).get(0);
        assertEquals("WAITING", v.getStatus());
        assertFalse(v.isCanLeave(), "教练已消课，不再提供请假");

        // 课程详情名单同步按正常上课显示
        ClassRosterVO roster = scheduleService.roster(manager(), c.getId(), today);
        assertEquals(1, roster.getStudents().size());
        assertEquals("WAITING", roster.getStudents().get(0).getStatus());
        assertEquals("教练已手动消课，按消课计", roster.getStudents().get(0).getMessage());

        // 下课后自动签到：不记请假、不重复扣课时，名单行记已签到并挂到手动消课记录上
        assertEquals(1, autoSignService.signDueLessons());
        assertLessons(9, studentMapper.selectById(s.getId()).getLessonCount(), "自动签到不重复扣");
        assertEquals(300, studentMapper.selectById(s.getId()).getPointCount(), "积分只发一次");
        ConsumptionRecord manual = consumptionMapper.selectOne(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId()));
        ScheduleLessonStudent row = rowOf(c.getId(), s.getId(), today);
        assertEquals(ScheduleLessonStudent.STATUS_SIGNED, row.getStatus(), "名单改记已签到");
        assertEquals(manual.getId(), row.getConsumptionId(), "名单行挂到手动消课记录");
        assertEquals(ScheduleLeave.STATUS_DONE, leaveMapper.selectById(
                leaveMapper.selectOne(new LambdaQueryWrapper<ScheduleLeave>()
                        .eq(ScheduleLeave::getClassId, c.getId())
                        .eq(ScheduleLeave::getStudentId, s.getId())).getId()).getStatus(), "请假按处理完记档");

        // 学员端最终显示已签到
        assertEquals(ScheduleLessonStudent.STATUS_SIGNED, scheduleService.upcomingOfStudent(s, 7).get(0).getStatus());
        assertEquals(1, consumptionMapper.selectCount(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId())), "不产生第二条消课记录");
    }

    /** ④ 已按请假记档（下课处理后）教练又手动消课：名单改回已签到、积分照发、学员端显示正常上课 */
    @Test
    void manualConsumeFlipsProcessedLeaveRow() {
        Assumptions.assumeTrue(LocalTime.now().isAfter(LocalTime.of(0, 30)), "凌晨 0:30 前跑不了这个用例");
        Coach me = insertCoach("翻转教练");
        Student s = insertStudent("翻转学员", 10, me.getId());
        LocalDate today = LocalDate.now();
        ScheduleClass c = onlyThisDay(insertClass(me, today, "00:01", "00:02", s.getId()), today);

        leaveToday(c.getId(), s.getId(), "先请了假");
        assertEquals(1, autoSignService.signDueLessons());
        assertEquals(ScheduleLessonStudent.STATUS_LEAVE, rowOf(c.getId(), s.getId(), today).getStatus());
        assertLessons(10, studentMapper.selectById(s.getId()).getLessonCount(), "请假不扣课时");
        assertEquals(0, studentMapper.selectById(s.getId()).getPointCount());

        // 教练又手动消课：以消课为准，学员端同步调整显示
        consumeOne(s.getId(), "1");
        assertLessons(9, studentMapper.selectById(s.getId()).getLessonCount());
        assertEquals(300, studentMapper.selectById(s.getId()).getPointCount(), "积分正常加上");
        ScheduleLessonStudent row = rowOf(c.getId(), s.getId(), today);
        assertEquals(ScheduleLessonStudent.STATUS_SIGNED, row.getStatus(), "名单从请假改回已签到");
        assertNotEquals(null, row.getConsumptionId(), "挂到本次手动消课记录");
        assertEquals(ScheduleLessonStudent.STATUS_SIGNED,
                scheduleService.upcomingOfStudent(s, 7).get(0).getStatus(), "学员端显示正常上课");
    }
}
