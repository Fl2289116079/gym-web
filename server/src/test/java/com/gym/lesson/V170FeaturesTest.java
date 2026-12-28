package com.gym.lesson;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.BookingDTO;
import com.gym.lesson.dto.CoachLeaveDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.ScheduleBooking;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ScheduleAutoSignService;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.service.ScheduleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v1.7.0（V7.0 需求文档）教练补记请假，两条用例：
 * 课已自动签到后补请假（第二天补前一天的也可以）——课时、当日上课积分退回，消课记录删除，名单记请假；
 * 课还没下课处理时补请假——固定学员记待处理请假、约课的直接取消。
 */
class V170FeaturesTest extends ServiceTestBase {

    @Autowired
    private ScheduleBookingService bookingService;
    @Autowired
    private ScheduleAutoSignService autoSignService;
    @Autowired
    private ScheduleService scheduleService;

    @Test
    void coachLeaveAfterAutoSignRefundsLessonAndPoints() {
        Coach me = insertCoach("补假教练");
        Student s = insertStudent("签到学员", 5, me.getId());
        // 上周这一天的课：跑一遍自动签到让它进入「已处理」状态（今天同一时段的课是否已下课视运行时间而定，不影响断言）
        LocalDate d = LocalDate.now().minusWeeks(1);
        ScheduleClass c = insertClass(me, d, "18:00", "19:30", s.getId());
        autoSignService.signDueLessons();

        Student afterSign = studentMapper.selectById(s.getId());
        BigDecimal lessonsAfterSign = afterSign.getLessonCount();
        int pointsAfterSign = afterSign.getPointCount();
        long recordsAfterSign = consumptionMapper.selectCount(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId()));
        assertTrue(lessonsAfterSign.compareTo(new BigDecimal(5)) < 0, "自动签到应已扣课时");
        assertTrue(pointsAfterSign > 0, "自动签到应已发当日积分");

        // 教练补记请假：退回当次扣的课时（18:00–19:30 共 1.5 小时，v1.9.0 起扣 1.5 节）与当日 300 积分，
        // 删掉那次消课记录，名单改记请假
        CoachLeaveDTO dto = new CoachLeaveDTO();
        dto.setDate(d);
        dto.setReason("忘点请假");
        bookingService.coachLeave(coach(me.getId()), c.getId(), s.getId(), dto);

        Student fresh = studentMapper.selectById(s.getId());
        // 补记请假退回的是那次签到扣的 1.5 节（90 分钟档），按「签到后 → 退回后」的差值断言：
        // 若套件在 19:30 之后跑，今天同时段的课也会被自动签到（多扣 1.5），绝对值断言就会假失败
        assertEquals(0, com.gym.lesson.common.LessonHours.nvl(fresh.getLessonCount())
                .compareTo(lessonsAfterSign.add(new BigDecimal("1.5"))), "课时退回当次所扣的 1.5 节");
        assertEquals(pointsAfterSign - 300, fresh.getPointCount(), "当日上课积分扣回");
        assertEquals(recordsAfterSign - 1, consumptionMapper.selectCount(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId())), "那次消课记录删除");
        ScheduleLessonStudent row = lessonStudentMapper.selectOne(new LambdaQueryWrapper<ScheduleLessonStudent>()
                .eq(ScheduleLessonStudent::getClassId, c.getId())
                .eq(ScheduleLessonStudent::getStudentId, s.getId())
                .eq(ScheduleLessonStudent::getLessonDate, d));
        assertNotNull(row);
        assertEquals(ScheduleLessonStudent.STATUS_LEAVE, row.getStatus(), "名单改记请假");

        // 再补一次：已请过假
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.coachLeave(coach(me.getId()), c.getId(), s.getId(), dto)).getMessage()
                .contains("已经请过假"));
    }

    @Test
    void coachLeaveBeforeLessonEndsBooksAndLeaves() {
        Coach me = insertCoach("补假教练二");
        Student fixed = insertStudent("固定学员二", 5, me.getId());
        Student guest = insertStudent("约课学员二", 5, me.getId());
        LocalDate date = LocalDate.now().plusDays(3);
        ScheduleClass c = insertClass(me, date, "18:00", "19:30", fixed.getId());

        // 约课学员约上了这节课
        BookingDTO b = new BookingDTO();
        b.setClassId(c.getId());
        b.setDate(date);
        assertEquals(ScheduleBooking.STATUS_BOOKED, bookingService.book(studentUser(guest.getId()), b).getStatus());

        // 教练给约课学员补请假：约课直接取消，名单里没有他
        CoachLeaveDTO dto = new CoachLeaveDTO();
        dto.setDate(date);
        bookingService.coachLeave(coach(me.getId()), c.getId(), guest.getId(), dto);
        ScheduleBooking cancelled = bookingMapper.selectOne(new LambdaQueryWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getStudentId, guest.getId()));
        assertEquals(ScheduleBooking.STATUS_CANCELLED, cancelled.getStatus());
        assertEquals(0, consumptionMapper.selectCount(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, guest.getId())), "没下课不产生消课记录");

        // 教练给固定学员补请假：记一条待处理请假，名单里也没有他
        bookingService.coachLeave(coach(me.getId()), c.getId(), fixed.getId(), dto);
        assertEquals(1, leaveMapper.selectCount(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getClassId, c.getId())
                .eq(ScheduleLeave::getStudentId, fixed.getId())
                .eq(ScheduleLeave::getLessonDate, date)
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)));
        assertTrue(scheduleRosterEmpty(c, date), "两个人都请了假，名单为空");

        // 重复补请假报错
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.coachLeave(coach(me.getId()), c.getId(), fixed.getId(), dto)).getMessage()
                .contains("已经请过假"));

        // 不在名单里的学员不能补请假
        Student outsider = insertStudent("无关学员", 5, me.getId());
        assertTrue(assertThrows(BusinessException.class,
                () -> bookingService.coachLeave(coach(me.getId()), c.getId(), outsider.getId(), dto)).getMessage()
                .contains("不在"));
    }

    private boolean scheduleRosterEmpty(ScheduleClass c, LocalDate date) {
        return scheduleService.plannedRoster(c, date).isEmpty();
    }
}
