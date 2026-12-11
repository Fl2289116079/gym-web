package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.BookingDTO;
import com.gym.lesson.dto.LeaveDTO;
import com.gym.lesson.entity.Notification;
import com.gym.lesson.entity.ScheduleBooking;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.ScheduleBookingMapper;
import com.gym.lesson.mapper.ScheduleClassMapper;
import com.gym.lesson.mapper.ScheduleLeaveMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.BookingOptionVO;
import com.gym.lesson.vo.BookingResultVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 学员端约课 / 候补 / 请假（v1.5.0，V5.0 需求文档）。
 *
 * - 约课：学员最多提前一周，临时调到课表里的其它班级，只改当次课；这一周原班级的课不自动签到，
 *   下一次仍按原时间（要长期换课由教练 / 馆长在学员编辑里改）。
 *   v1.6.0 起自己的固定班级也能约——作为「这节课会来上课」的报到，同样通知教练；不占额外名额、不产生调换。
 * - 满员：班级人数达到最高人数时约不进，可以候补；有人请假或取消约课空出名额，按候补先后自动补进，并通知学员。
 * - 请假：上课 1 小时前可在学员端请假，那节课不自动签到；教练收到通知。
 *
 * 约课、请假、候补补进都先锁班级行（SELECT ... FOR UPDATE），按班级串行——
 * 否则两个人同时抢最后一个名额会都约上。学员 ID 一律取自登录态，接口不接受「替别人约课」的入参。
 */
@Service
@RequiredArgsConstructor
public class ScheduleBookingService {

    /** 请假 / 约课须在上课前多少小时（含当天的课） */
    private static final int LEAD_HOURS = 1;

    private final ScheduleClassMapper classMapper;
    private final ScheduleBookingMapper bookingMapper;
    private final ScheduleLeaveMapper leaveMapper;
    private final StudentMapper studentMapper;
    private final ScheduleService scheduleService;
    private final NotificationService notificationService;
    private final OperationLogService logService;

    /** 约课；班级已满且 waitlistOk 时进入候补 */
    @Transactional(rollbackFor = Exception.class)
    public BookingResultVO book(LoginUser op, BookingDTO dto) {
        Student student = requireStudent(op);
        ScheduleClass c = lockClass(dto.getClassId());
        LocalDate d = dto.getDate();
        LocalDateTime now = LocalDateTime.now();
        assertOccurrence(c, d);
        if (!now.isBefore(ScheduleService.lessonStart(c, d).minusHours(LEAD_HOURS))
                || d.isAfter(LocalDate.now().plusDays(7))) {
            throw BusinessException.bad("约课须在上课 1 小时前，且最多提前一周");
        }
        // v1.6.0：固定班级也能约——等于向教练「报到」这节课会来，同样通知教练；调换与候补都不适用于自己的班
        boolean ownClass = scheduleService.fixedClassIdsOf(student.getId()).contains(c.getId());
        ScheduleBooking existing = activeBooking(student.getId(), c.getId(), d);
        if (existing != null) {
            throw BusinessException.bad(ScheduleBooking.STATUS_BOOKED.equals(existing.getStatus())
                    ? "你已经约了这节课" : "你已经在候补这节课了");
        }
        // 自己的班名额本来就是自己的：不受满员限制，也不产生调换（调换会让另一节原课白白不签到）
        boolean full = !ownClass && isFull(c, d);
        if (full && !Boolean.TRUE.equals(dto.getWaitlistOk())) {
            throw BusinessException.bad("该班级已满（上限 " + c.getCapacity() + " 人），可以选择候补");
        }
        Long fromClassId = ownClass ? null : resolveFrom(student, c, d, dto.getFromClassId());
        if (ownClass) {
            // 先请了假又改主意来上课：把这条待处理的请假撤销，不然名单里「既请假又约课」
            leaveMapper.delete(new LambdaQueryWrapper<ScheduleLeave>()
                    .eq(ScheduleLeave::getClassId, c.getId())
                    .eq(ScheduleLeave::getStudentId, student.getId())
                    .eq(ScheduleLeave::getLessonDate, d)
                    .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING));
        }

        ScheduleBooking b = new ScheduleBooking();
        b.setBranchId(c.getBranchId());
        b.setStudentId(student.getId());
        b.setToClassId(c.getId());
        b.setFromClassId(fromClassId);
        b.setLessonDate(d);
        b.setType(full ? ScheduleBooking.TYPE_WAITLIST : ScheduleBooking.TYPE_BOOKING);
        b.setStatus(full ? ScheduleBooking.STATUS_WAITING : ScheduleBooking.STATUS_BOOKED);
        bookingMapper.insert(b);

        String what = ScheduleService.lessonLabel(c, d) + " " + c.getProject();
        notificationService.toCoach(c.getCoachId(), Notification.TYPE_BOOKING, full ? "学员候补" : "新约课",
                "「" + student.getName() + "」" + (full ? "候补：" : "约课：") + what, coachLink(c, d));
        logService.record(op, "BOOKING_CREATE", student.getName(),
                (full ? "候补：" : "约课：") + student.getName() + " → " + what
                        + (fromClassId == null ? "" : "（调换原班级 ID=" + fromClassId + "）"));

        BookingResultVO vo = new BookingResultVO();
        vo.setStatus(b.getStatus());
        vo.setMessage(full ? "班级已满，已加入候补；有人请假会自动补进并通知你"
                : "约课成功：" + ScheduleService.weekdayName(c.getWeekday()) + " " + d.getMonthValue() + "月"
                + d.getDayOfMonth() + "日 " + ScheduleService.hm(c.getStartTime()) + "–" + ScheduleService.hm(c.getEndTime())
                + (fromClassId == null ? "" : "（这一周原班级的课不再签到）"));
        return vo;
    }

    /** 取消约课或候补；约上的那个名额随即补给候补的学员 */
    @Transactional(rollbackFor = Exception.class)
    public void cancelBooking(LoginUser op, Long bookingId) {
        Student student = requireStudent(op);
        ScheduleBooking b = bookingMapper.selectById(bookingId);
        if (b == null || !Objects.equals(b.getStudentId(), student.getId())) {
            throw BusinessException.forbidden("约课不存在或无权操作");
        }
        ScheduleClass c = lockClass(b.getToClassId());
        cancel(op, student, c, b, "取消约课");
    }

    /** 请假：那节课不自动签到；约课的那节课请假等于取消约课 */
    @Transactional(rollbackFor = Exception.class)
    public void leave(LoginUser op, LeaveDTO dto) {
        Student student = requireStudent(op);
        ScheduleClass c = lockClass(dto.getClassId());
        LocalDate d = dto.getDate();
        assertOccurrence(c, d);
        if (!LocalDateTime.now().isBefore(ScheduleService.lessonStart(c, d).minusHours(LEAD_HOURS))) {
            throw BusinessException.bad("需在上课 1 小时前请假，请联系教练或馆长处理");
        }
        ScheduleBooking b = activeBooking(student.getId(), c.getId(), d);
        if (b != null) {
            cancel(op, student, c, b, "请假");
            return;
        }
        if (!scheduleService.fixedClassIdsOf(student.getId()).contains(c.getId())) {
            throw BusinessException.bad("该班级不是你的固定班级");
        }
        if (leaveMapper.selectCount(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getClassId, c.getId())
                .eq(ScheduleLeave::getStudentId, student.getId())
                .eq(ScheduleLeave::getLessonDate, d)
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)) > 0) {
            throw BusinessException.bad("这节课已经请过假了");
        }
        ScheduleLeave l = new ScheduleLeave();
        l.setBranchId(c.getBranchId());
        l.setClassId(c.getId());
        l.setStudentId(student.getId());
        l.setLessonDate(d);
        l.setReason(dto.getReason() == null ? "" : dto.getReason().trim());
        l.setStatus(ScheduleLeave.STATUS_PENDING);
        leaveMapper.insert(l);

        String what = ScheduleService.lessonLabel(c, d) + " " + c.getProject();
        notificationService.toCoach(c.getCoachId(), Notification.TYPE_LEAVE, "学员请假",
                "「" + student.getName() + "」请假：" + what
                        + (l.getReason().isEmpty() ? "" : "（" + l.getReason() + "）"), coachLink(c, d));
        logService.record(op, "LEAVE_CREATE", student.getName(), "学员请假：" + student.getName() + " " + what
                + (l.getReason().isEmpty() ? "" : "，原因：" + l.getReason()));
        // 空出的名额马上补给候补的学员
        promote(c, d);
    }

    // ==================== 内部工具 ====================
    private void cancel(LoginUser op, Student student, ScheduleClass c, ScheduleBooking b, String action) {
        // 行锁读到的可能是刚被候补补进 / 已结束的那一行，以加锁后的状态为准
        ScheduleBooking current = bookingMapper.selectById(b.getId());
        if (current == null || !(ScheduleBooking.STATUS_BOOKED.equals(current.getStatus())
                || ScheduleBooking.STATUS_WAITING.equals(current.getStatus()))) {
            throw BusinessException.bad("这节约课已经结束或已取消");
        }
        if (!LocalDateTime.now().isBefore(ScheduleService.lessonStart(c, current.getLessonDate()))) {
            throw BusinessException.bad("课已经开始了，不能" + action);
        }
        bookingMapper.update(null, new LambdaUpdateWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getId, current.getId())
                .set(ScheduleBooking::getStatus, ScheduleBooking.STATUS_CANCELLED));
        String what = ScheduleService.lessonLabel(c, current.getLessonDate()) + " " + c.getProject();
        notificationService.toCoach(c.getCoachId(), Notification.TYPE_BOOKING_CANCEL, "取消约课",
                "「" + student.getName() + "」" + action + "：" + what, coachLink(c, current.getLessonDate()));
        logService.record(op, "BOOKING_CANCEL", student.getName(), action + "：" + student.getName() + " " + what);
        // 空出的名额补给候补：固定学员取消自己班级的报到没有空出名额（固定名额一直在），不触发补进
        if (ScheduleBooking.STATUS_BOOKED.equals(current.getStatus())
                && !scheduleService.fixedClassIdsOf(student.getId()).contains(c.getId())) {
            promote(c, current.getLessonDate());
        }
    }

    /** 有人请假 / 取消约课后空出名额：按候补先后补进，通知学员与教练。调用方须已锁住班级行 */
    public void promote(ScheduleClass c, LocalDate d) {
        if (c.getCapacity() == null || c.getCapacity() <= 0) {
            return;
        }
        for (ScheduleBooking b : bookingMapper.selectList(new LambdaQueryWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getToClassId, c.getId())
                .eq(ScheduleBooking::getLessonDate, d)
                .eq(ScheduleBooking::getStatus, ScheduleBooking.STATUS_WAITING)
                .orderByAsc(ScheduleBooking::getId))) {
            if (isFull(c, d)) {
                break;
            }
            bookingMapper.update(null, new LambdaUpdateWrapper<ScheduleBooking>()
                    .eq(ScheduleBooking::getId, b.getId())
                    .set(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED));
            Student s = studentMapper.selectById(b.getStudentId());
            String name = s == null ? "学员" : s.getName();
            String what = ScheduleService.lessonLabel(c, d) + " " + c.getProject();
            notificationService.toStudent(b.getStudentId(), Notification.TYPE_WAITLIST_OK, "候补成功",
                    "你候补的 " + what + " 已补进，请按时上课", "/h5/home");
            notificationService.toCoach(c.getCoachId(), Notification.TYPE_BOOKING, "候补补进",
                    "「" + name + "」候补补进：" + what, coachLink(c, d));
        }
    }

    private boolean isFull(ScheduleClass c, LocalDate d) {
        return c.getCapacity() != null && c.getCapacity() > 0
                && scheduleService.plannedRoster(c, d).size() >= c.getCapacity();
    }

    /** 约课时调换哪一节原课：指定了就用指定的；没指定且这一周只有一节可调换的原课，就调换那一节 */
    private Long resolveFrom(Student student, ScheduleClass target, LocalDate d, Long requested) {
        List<BookingOptionVO.FromOption> options = scheduleService.fromOptionsOf(student, d).stream()
                .filter(o -> !Objects.equals(o.getClassId(), target.getId())).toList();
        if (requested != null) {
            if (options.stream().noneMatch(o -> Objects.equals(o.getClassId(), requested))) {
                throw BusinessException.bad("要调换的原课程已经上过或已请假，请重新选择");
            }
            return requested;
        }
        return options.size() == 1 ? options.get(0).getClassId() : null;
    }

    private ScheduleBooking activeBooking(Long studentId, Long classId, LocalDate d) {
        return bookingMapper.selectOne(new LambdaQueryWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getStudentId, studentId)
                .eq(ScheduleBooking::getToClassId, classId)
                .eq(ScheduleBooking::getLessonDate, d)
                .in(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED, ScheduleBooking.STATUS_WAITING)
                .last("LIMIT 1"));
    }

    /** 这一天这个班确实有课，且还没停用 */
    private void assertOccurrence(ScheduleClass c, LocalDate d) {
        if (!ScheduleService.occursOn(c, d) || !Integer.valueOf(1).equals(c.getStatus())) {
            throw BusinessException.bad("这一天没有这节课，请重新选择");
        }
    }

    private ScheduleClass lockClass(Long classId) {
        ScheduleClass c = classId == null ? null : classMapper.selectByIdForUpdate(classId);
        if (c == null) {
            throw BusinessException.forbidden("班级不存在或无权操作");
        }
        return c;
    }

    private Student requireStudent(LoginUser op) {
        if (!RoleConst.STUDENT.equals(op.getRole()) || op.getStudentId() == null) {
            throw BusinessException.forbidden("仅学员账号可使用学员端功能");
        }
        Student s = studentMapper.selectById(op.getStudentId());
        if (s == null || (s.getIsArchived() != null && s.getIsArchived() == 1)) {
            throw BusinessException.bad("学员档案不存在或已归档");
        }
        return s;
    }

    private String coachLink(ScheduleClass c, LocalDate d) {
        return "/schedule/class/" + c.getId() + "?date=" + d;
    }
}
