package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.BookingDTO;
import com.gym.lesson.dto.LeaveDTO;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.dto.ScheduleClassDTO;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.GymBranch;
import com.gym.lesson.entity.Notification;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.ScheduleBooking;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.GymBranchMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.CoachService;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.ScheduleAutoSignService;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.MeCourseVO;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v1.5.0（V5.0 需求文档）的三个关键点，各一条用例：
 * 下课后自动签到（只签一次、请假不扣、课时不足不扣并通知）、满员候补与请假后自动补进、分馆数据隔离。
 */
class V150FeaturesTest extends ServiceTestBase {

    @Autowired
    private ScheduleService scheduleService;
    @Autowired
    private ScheduleAutoSignService autoSignService;
    @Autowired
    private ScheduleBookingService bookingService;
    @Autowired
    private StudentService studentService;
    @Autowired
    private CoachService coachService;
    @Autowired
    private ConsumptionService consumptionService;
    @Autowired
    private com.gym.lesson.service.PointService pointService;
    @Autowired
    private GymBranchMapper branchMapper;

    private Long seedAccount(String role, Long coachId, Long studentId, Long branchId) {
        SysUser u = new SysUser();
        u.setUsername("v150-" + role.toLowerCase() + "-" + (coachId == null ? studentId : coachId));
        u.setPassword(BCrypt.hashpw("pw-123456", BCrypt.gensalt()));
        u.setRealName("v150账号");
        u.setRole(role);
        u.setCoachId(coachId);
        u.setStudentId(studentId);
        u.setBranchId(branchId);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
        return u.getId();
    }

    private static final com.gym.lesson.common.PageParam PAGE = new com.gym.lesson.common.PageParam();

    /** 今天很早就上完的一节课（已经下课，就等自动签到） */
    private ScheduleClass pastClassToday(Coach coach, Long... studentIds) {
        Assumptions.assumeTrue(LocalTime.now().isAfter(LocalTime.of(0, 30)), "凌晨 0:30 前跑不了这个用例");
        ScheduleClass c = insertClass(coach, LocalDate.now(), "00:01", "00:02", studentIds);
        // 生效日期改成今天：之前几周的课不算，只处理今天这一节
        classMapper.update(null, new LambdaUpdateWrapper<ScheduleClass>()
                .eq(ScheduleClass::getId, c.getId()).set(ScheduleClass::getValidFrom, LocalDate.now()));
        return c;
    }

    @Test
    void autoSignDeductsOnceSkipsLeaveAndReportsInsufficient() {
        Coach me = insertCoach("自动签到教练");
        Student ok = insertStudent("到课学员", 10, me.getId());
        Student absent = insertStudent("请假学员", 10, me.getId());
        Student empty = insertStudent("没课时学员", 0, me.getId());
        seedAccount(RoleConst.COACH, me.getId(), null, 1L);
        seedAccount(RoleConst.STUDENT, null, empty.getId(), 1L);
        ScheduleClass c = pastClassToday(me, ok.getId(), absent.getId(), empty.getId());
        // 请假记录：凌晨跑用例时早过了「上课 1 小时前」，所以直接插入，不走出入口的截止校验
        ScheduleLeave leave = new ScheduleLeave();
        leave.setBranchId(1L);
        leave.setClassId(c.getId());
        leave.setStudentId(absent.getId());
        leave.setLessonDate(LocalDate.now());
        leave.setReason("");
        leave.setStatus(ScheduleLeave.STATUS_PENDING);
        leaveMapper.insert(leave);

        assertEquals(1, autoSignService.signDueLessons());
        assertEquals(9, studentMapper.selectById(ok.getId()).getLessonCount(), "下课后自动扣 1 节");
        assertEquals(10, studentMapper.selectById(absent.getId()).getLessonCount(), "请假不扣课时");
        assertEquals(0, studentMapper.selectById(empty.getId()).getLessonCount(), "课时不足不扣成负数");
        ConsumptionRecord r = consumptionMapper.selectOne(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, ok.getId()));
        assertEquals(ConsumptionRecord.SOURCE_AUTO, r.getSource());
        assertNotNull(r.getScheduleLessonId(), "记录指回课次");
        assertEquals(1L, r.getBranchId(), "记录带学员的分馆");
        assertEquals(me.getId(), r.getCoachId());
        assertEquals(300, studentMapper.selectById(ok.getId()).getPointCount(), "每日上课积分照常发放");
        assertEquals(ScheduleLessonStudent.STATUS_LEAVE, lessonStudentMapper.selectOne(
                new LambdaQueryWrapper<ScheduleLessonStudent>().eq(ScheduleLessonStudent::getStudentId, absent.getId())).getStatus());
        assertEquals(ScheduleLessonStudent.STATUS_SKIPPED, lessonStudentMapper.selectOne(
                new LambdaQueryWrapper<ScheduleLessonStudent>().eq(ScheduleLessonStudent::getStudentId, empty.getId())).getStatus());
        assertEquals(ScheduleLeave.STATUS_DONE, leaveMapper.selectById(leave.getId()).getStatus());

        // 再跑一遍：同一节课只签一次
        assertEquals(0, autoSignService.signDueLessons());
        assertEquals(9, studentMapper.selectById(ok.getId()).getLessonCount());
        assertEquals(1, consumptionMapper.selectCount(null));
        assertEquals(1, lessonMapper.selectCount(null));

        // 通知：教练收到「有学员未能自动签到」，没课时的学员收到提醒
        assertEquals(1, notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getType, Notification.TYPE_AUTO_SIGN_FAILED)
                .eq(Notification::getUserId, userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getCoachId, me.getId())).getId())));
    }

    @Test
    void fullClassGoesWaitlistAndLeavePromotesWaitlist() {
        Coach me = insertCoach("约课教练");
        Student fixed = insertStudent("固定学员", 10, me.getId());
        Student guest = insertStudent("约课学员", 10, me.getId());
        seedAccount(RoleConst.COACH, me.getId(), null, 1L);
        seedAccount(RoleConst.STUDENT, null, guest.getId(), 1L);
        LocalDate date = LocalDate.now().plusDays(3);
        ScheduleClassDTO d = new ScheduleClassDTO();
        d.setProject("跆拳道");
        d.setWeekday(date.getDayOfWeek().getValue());
        d.setStartTime("18:00");
        d.setEndTime("19:30");
        d.setCoachId(me.getId());
        d.setCapacity(1);
        d.setStudentIds(List.of(fixed.getId()));
        ScheduleClass c = classMapper.selectById(scheduleService.create(manager(), d).getClassId());

        // 名额已被固定学员占满：不接受候补时提示已满，接受则进入候补
        BookingDTO b = new BookingDTO();
        b.setClassId(c.getId());
        b.setDate(date);
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.book(studentUser(guest.getId()), b)).getMessage().contains("已满"));
        b.setWaitlistOk(true);
        assertEquals(ScheduleBooking.STATUS_WAITING, bookingService.book(studentUser(guest.getId()), b).getStatus());
        assertEquals(1, scheduleService.plannedRoster(c, date).size(), "候补的不占名额");
        MeCourseVO waiting = scheduleService.upcomingOfStudent(guest, 7).get(0);
        assertEquals(ScheduleBooking.TYPE_WAITLIST, waiting.getType());
        assertEquals("WAITING", waiting.getStatus());
        assertTrue(waiting.isCanCancelBooking());

        // 固定学员请假：不扣课时，空出的名额自动补给候补的学员
        LeaveDTO leave = new LeaveDTO();
        leave.setClassId(c.getId());
        leave.setDate(date);
        leave.setReason("生病");
        bookingService.leave(studentUser(fixed.getId()), leave);
        assertEquals(ScheduleBooking.STATUS_BOOKED,
                bookingMapper.selectOne(new LambdaQueryWrapper<ScheduleBooking>().eq(ScheduleBooking::getStudentId, guest.getId())).getStatus());
        List<Long> roster = scheduleService.plannedRoster(c, date).stream().map(ScheduleService.RosterEntry::studentId).toList();
        assertEquals(List.of(guest.getId()), roster, "请假的人不在名单里，候补的补了进来");
        assertEquals(1, scheduleService.upcomingOfStudent(guest, 7).stream()
                .filter(v -> ScheduleBooking.TYPE_BOOKING.equals(v.getType())).count(), "学员端看到这节已约上");

        // 自己的固定班级也能约（v1.6.0）：等于向教练报到，约上后先前待处理的请假自动撤销
        BookingDTO own = new BookingDTO();
        own.setClassId(c.getId());
        own.setDate(date);
        ScheduleBooking ownBooking =
                bookingMapper.selectOne(new LambdaQueryWrapper<ScheduleBooking>().eq(ScheduleBooking::getStudentId, fixed.getId()));
        assertNull(ownBooking);
        assertEquals(ScheduleBooking.STATUS_BOOKED, bookingService.book(studentUser(fixed.getId()), own).getStatus());
        assertEquals(0, leaveMapper.selectCount(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getStudentId, fixed.getId())
                .eq(ScheduleLeave::getLessonDate, date)
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)), "改主意来上课，待处理的请假自动撤销");
        // 自己的班约课不新增名额行（固定 + 已约上的人，没有重复），课程列表也合并成一条
        assertEquals(List.of(fixed.getId(), guest.getId()), scheduleService.plannedRoster(c, date).stream()
                .map(ScheduleService.RosterEntry::studentId).sorted().toList(), "约自己的班不产生第二个名单行");
        List<MeCourseVO> ownCourses = scheduleService.upcomingOfStudent(fixed, 7);
        assertEquals(1, ownCourses.size(), "自己的班约课后课程列表还是一条");
        assertEquals(ScheduleBooking.TYPE_BOOKING, ownCourses.get(0).getType());
        assertNotNull(ownCourses.get(0).getBookingId(), "带 bookingId 才能取消报到");

        // 通知：教练收到 候补、请假、候补补进、固定学员报到
        Long coachUserId = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getCoachId, me.getId())).getId();
        assertEquals(4, notificationMapper.selectCount(new LambdaQueryWrapper<Notification>().eq(Notification::getUserId, coachUserId)));
        assertEquals(1, notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getStudentId, guest.getId())).getId())
                .eq(Notification::getType, Notification.TYPE_WAITLIST_OK)));
    }

    @Test
    void branchAdminOnlySeesOwnBranchData() {
        // 第二个分馆：自己的教练、学员和一条消课记录
        GymBranch b2 = new GymBranch();
        b2.setName("二馆");
        b2.setStatus(1);
        branchMapper.insert(b2);
        Coach c1 = insertCoach("一馆教练");
        Coach c2 = insertCoach("二馆教练");
        coachMapper.update(null, new LambdaUpdateWrapper<Coach>().eq(Coach::getId, c2.getId()).set(Coach::getBranchId, b2.getId()));
        Student s1 = insertStudent("一馆学员", 10, c1.getId());
        Student s2 = insertStudent("二馆学员", 10, c2.getId());
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, s2.getId()).set(Student::getBranchId, b2.getId()));
        insertRecord(s1.getId(), 10, 9);
        ConsumptionRecord r2 = insertRecord(s2.getId(), 10, 9);
        consumptionMapper.update(null, new LambdaUpdateWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getId, r2.getId()).set(ConsumptionRecord::getBranchId, b2.getId()));

        LoginUser admin2 = manager();
        admin2.setId(1001L);
        admin2.setBranchId(b2.getId());

        assertEquals(List.of("二馆学员"), BranchScope.call(b2.getId(), () -> studentService
                .page(new StudentQueryDTO(), admin2).getList().stream().map(v -> v.getName()).toList()));
        assertEquals(List.of("二馆学员"), BranchScope.call(b2.getId(), () -> consumptionService
                .page(new RecordQueryDTO(), admin2).getList().stream().map(v -> v.getStudentName()).toList()));
        assertEquals(List.of("二馆教练"), BranchScope.call(b2.getId(), () -> coachService
                .list(admin2, null).stream().map(v -> v.getName()).toList()));
        // 别的馆的学员按 ID 也访问不到（403），续费记录带学员的分馆
        assertEquals(403, assertThrows(BusinessException.class, () -> BranchScope.call(b2.getId(),
                () -> studentService.detail(s1.getId(), admin2))).getCode());
        RenewDTO renew = new RenewDTO();
        renew.setPrice(new BigDecimal("1000"));
        renew.setLessonCount(5);
        BranchScope.run(b2.getId(), () -> studentService.renew(admin2, s2.getId(), renew));
        assertEquals(b2.getId(), renewalMapper.selectOne(new LambdaQueryWrapper<RenewalRecord>()
                .eq(RenewalRecord::getStudentId, s2.getId())).getBranchId());

        // 超级管理员不按分馆过滤，看得到全部；积分栏目可按 branchId 切换（v1.5.0 补充）
        assertEquals(2, studentService.page(new StudentQueryDTO(), superAdmin()).getTotal());
        assertEquals(2, pointService.pageStudents(null, null, PAGE, superAdmin()).getTotal());
        assertEquals(List.of("二馆学员"), pointService.pageStudents(null, b2.getId(), PAGE, superAdmin())
                .getList().stream().map(com.gym.lesson.vo.PointStudentVO::getName).toList());
        assertEquals(b2.getId(), pointService.pageStudents(null, null, PAGE, superAdmin()).getList().stream()
                .filter(v -> "二馆学员".equals(v.getName())).findFirst().orElseThrow().getBranchId(), "积分列表挂分馆来源");
        assertNull(BranchScope.get(), "用完上下文要清干净");
    }
}
