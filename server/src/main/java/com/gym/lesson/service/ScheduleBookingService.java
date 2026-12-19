package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.LessonHours;
import com.gym.lesson.dto.BookingDTO;
import com.gym.lesson.dto.CoachLeaveDTO;
import com.gym.lesson.dto.LeaveDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Notification;
import com.gym.lesson.entity.ScheduleBooking;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.ScheduleLesson;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.ScheduleBookingMapper;
import com.gym.lesson.mapper.ScheduleClassMapper;
import com.gym.lesson.mapper.ScheduleLeaveMapper;
import com.gym.lesson.mapper.ScheduleLessonStudentMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.BookingOptionVO;
import com.gym.lesson.vo.BookingResultVO;
import com.gym.lesson.vo.LeaveRefundVO;
import com.gym.lesson.vo.StudentLeaveResultVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 学员端约课 / 候补 / 请假（v1.5.0，V5.0 需求文档）。
 *
 * - 约课：学员最多提前一周，临时调到课表里的其它班级，只改当次课；这一周原班级的课不自动签到，
 *   下一次仍按原时间（要长期换课由教练 / 馆长在学员编辑里改）。
 *   v1.7.0 起自己的固定班级不再提供约课（首页已显示这些课，约课处只列别人的班）。
 * - 满员：班级人数达到最高人数时约不进，可以候补；有人请假或取消约课空出名额，按候补先后自动补进，并通知学员。
 * - 请假：上课 1 小时前可在学员端请假，那节课不自动签到；教练收到通知。
 *   v1.7.0 起教练也能在课程详情里补记请假（时间不限，已签到的那节会退回课时与积分，见 coachLeave）。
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
    private final ScheduleLessonStudentMapper lessonStudentMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final StudentMapper studentMapper;
    private final StudentService studentService;
    private final ScheduleService scheduleService;
    private final PointService pointService;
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
        // v1.7.0：自己的固定班级不再提供约课（首页已显示，约课处只列别人的班）——v1.6.0 的「约自己的班报到」取消
        if (scheduleService.fixedClassIdsOf(student.getId()).contains(c.getId())) {
            throw BusinessException.bad("这是你的固定班级，不用约课；在首页可查看你的课程");
        }
        ScheduleBooking existing = activeBooking(student.getId(), c.getId(), d);
        if (existing != null) {
            throw BusinessException.bad(ScheduleBooking.STATUS_BOOKED.equals(existing.getStatus())
                    ? "你已经约了这节课" : "你已经在候补这节课了");
        }
        boolean full = isFull(c, d);
        if (full && !Boolean.TRUE.equals(dto.getWaitlistOk())) {
            throw BusinessException.bad("该班级已满（上限 " + c.getCapacity() + " 人），可以选择候补");
        }
        Long fromClassId = resolveFrom(student, c, d, dto.getFromClassId());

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

    /**
     * 请假：那节课不自动签到；约课的那节课请假等于取消约课。
     * v1.10.0（V1.10.0 需求文档）：当天的课当天内都可以请假（下课自动签到处理完为止）；
     * 非当天的课仍须上课 1 小时前。处理完的课次不能再请，请教练或馆长在记录里补记（会退回课时与积分）。
     */
    @Transactional(rollbackFor = Exception.class)
    public void leave(LoginUser op, LeaveDTO dto) {
        Student student = requireStudent(op);
        ScheduleClass c = lockClass(dto.getClassId());
        LocalDate d = dto.getDate();
        assertOccurrence(c, d);
        boolean today = d.equals(LocalDate.now());
        if (!today && !LocalDateTime.now().isBefore(ScheduleService.lessonStart(c, d).minusHours(LEAD_HOURS))) {
            throw BusinessException.bad("非当天的课程须在上课 1 小时前请假");
        }
        if (scheduleService.lessonProcessed(c.getId(), d)) {
            throw BusinessException.bad("这节课已经结束签到，如需补记请假请联系教练或馆长");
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
        String content = "「" + student.getName() + "」请假：" + what
                + (l.getReason().isEmpty() ? "" : "（" + l.getReason() + "）");
        notificationService.toCoach(c.getCoachId(), Notification.TYPE_LEAVE, "学员请假", content, coachLink(c, d));
        // v1.10.0：馆长端同步提示（同一分馆的全部馆长账号）
        notificationService.toBranchAdmins(c.getBranchId(), Notification.TYPE_LEAVE, "学员请假", content,
                coachLink(c, d));
        logService.record(op, "LEAVE_CREATE", student.getName(), "学员请假：" + student.getName() + " " + what
                + (l.getReason().isEmpty() ? "" : "，原因：" + l.getReason()));
        // 空出的名额马上补给候补的学员
        promote(c, d);
    }

    /**
     * 教练补记请假（v1.7.0，V7.0 需求文档）：教练在课程详情里给学员记请假，时间不限——
     * 忘了当场请，第二天给前一天的课补也可以。
     *
     * - 课还没下课处理：约课的直接取消（候补照常补进），固定学员记一条待处理请假（下课就不签到不扣课时）；
     *   学员端请假的时限限制在这里不适用。
     * - 课已下课处理（学员已被自动签到）：退回当时扣的课时、扣回当日发的上课积分、删除那次消课记录，
     *   名单行改记为请假；不限次卡没有课时余额，不受影响（积分照常退回）。
     *
     * v1.10.0 起返回退回数量（课时 / 积分），消课记录页的补记请假入口把文案直接展示给操作人；
     * 未下课处理的路径没有退回，返回数量为 0 的对象。
     */
    @Transactional(rollbackFor = Exception.class)
    public LeaveRefundVO coachLeave(LoginUser op, Long classId, Long studentId, CoachLeaveDTO dto) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员不能使用排课功能");
        }
        ScheduleClass c = scheduleService.requireClass(op, classId);
        LocalDate d = dto.getDate();
        assertOccurrence(c, d);
        Student student = studentMapper.selectByIdForUpdate(studentId);
        if (student == null) {
            throw BusinessException.bad("学员不存在");
        }
        String what = ScheduleService.lessonLabel(c, d) + " " + c.getProject();
        String reason = dto.getReason() == null ? "" : dto.getReason().trim();
        boolean member = scheduleService.fixedClassIdsOf(studentId).contains(c.getId());
        ScheduleBooking booking = activeBooking(studentId, c.getId(), d);

        ScheduleLesson lesson = scheduleService.lessonOf(c.getId(), d);
        if (lesson == null || !ScheduleLesson.STATUS_DONE.equals(lesson.getStatus())) {
            // 还没下课处理：约课的取消约课、固定学员记待处理请假，下课自动签到时就不算他
            if (!member && booking == null) {
                throw BusinessException.bad("该学员不在这节课的名单里");
            }
            if (booking != null) {
                bookingMapper.update(null, new LambdaUpdateWrapper<ScheduleBooking>()
                        .eq(ScheduleBooking::getId, booking.getId())
                        .in(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED, ScheduleBooking.STATUS_WAITING)
                        .set(ScheduleBooking::getStatus, ScheduleBooking.STATUS_CANCELLED));
            }
            if (member) {
                if (leaveMapper.selectCount(new LambdaQueryWrapper<ScheduleLeave>()
                        .eq(ScheduleLeave::getClassId, c.getId())
                        .eq(ScheduleLeave::getStudentId, studentId)
                        .eq(ScheduleLeave::getLessonDate, d)
                        .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)) > 0) {
                    throw BusinessException.bad("这节课已经请过假了");
                }
                ScheduleLeave l = new ScheduleLeave();
                l.setBranchId(c.getBranchId());
                l.setClassId(c.getId());
                l.setStudentId(studentId);
                l.setLessonDate(d);
                l.setReason(reason);
                l.setStatus(ScheduleLeave.STATUS_PENDING);
                leaveMapper.insert(l);
            }
            notificationService.toCoach(c.getCoachId(), Notification.TYPE_LEAVE, "补记请假",
                    "「" + student.getName() + "」教练补记请假：" + what + (reason.isEmpty() ? "" : "（" + reason + "）"),
                    coachLink(c, d));
            logService.record(op, "LEAVE_CREATE", student.getName(),
                    "教练补记请假：" + student.getName() + " " + what + (reason.isEmpty() ? "" : "，原因：" + reason));
            promote(c, d);
            return new LeaveRefundVO();
        }

        // 已下课处理过：按这一节的名单行退回
        ScheduleLessonStudent row = lessonStudentMapper.selectOne(new LambdaQueryWrapper<ScheduleLessonStudent>()
                .eq(ScheduleLessonStudent::getLessonId, lesson.getId())
                .eq(ScheduleLessonStudent::getStudentId, studentId)
                .last("LIMIT 1"));
        if (row == null) {
            throw BusinessException.bad("该学员不在这节课的名单里");
        }
        if (ScheduleLessonStudent.STATUS_LEAVE.equals(row.getStatus())) {
            throw BusinessException.bad("这节课已经请过假了");
        }
        if (scheduleService.swappedOutStudents(c.getId(), d).contains(studentId)) {
            throw BusinessException.bad("该学员这节课已约到其它班级上课，无需请假");
        }
        BigDecimal lessonsBack = BigDecimal.ZERO;
        int pointsBack = 0;
        if (ScheduleLessonStudent.STATUS_SIGNED.equals(row.getStatus()) && row.getConsumptionId() != null) {
            ConsumptionRecord r = consumptionMapper.selectById(row.getConsumptionId());
            if (r != null) {
                if (r.getLessonCount() != null && r.getLessonCount().compareTo(BigDecimal.ZERO) > 0) {
                    studentMapper.incrementLesson(studentId, r.getLessonCount());
                    lessonsBack = r.getLessonCount();
                }
                pointsBack = pointService.reverseDailyAward(student, r.getId(), op);
                consumptionMapper.deleteById(r.getId());
            }
        }
        lessonStudentMapper.update(null, new LambdaUpdateWrapper<ScheduleLessonStudent>()
                .eq(ScheduleLessonStudent::getId, row.getId())
                .set(ScheduleLessonStudent::getStatus, ScheduleLessonStudent.STATUS_LEAVE)
                .set(ScheduleLessonStudent::getConsumptionId, null)
                .set(ScheduleLessonStudent::getMessage, ""));

        notificationService.toCoach(c.getCoachId(), Notification.TYPE_LEAVE, "补记请假",
                "「" + student.getName() + "」教练补记请假：" + what + (reason.isEmpty() ? "" : "（" + reason + "）"),
                coachLink(c, d));
        notificationService.toStudent(studentId, Notification.TYPE_LEAVE, "教练已记请假",
                what + " 已由教练记为请假"
                        + (lessonsBack.compareTo(BigDecimal.ZERO) > 0 ? "，退回 " + LessonHours.fmt(lessonsBack) + " 节课时" : "")
                        + (pointsBack > 0 ? "、退回 " + pointsBack + " 积分" : ""), "/h5/home");
        logService.record(op, "LEAVE_CREATE", student.getName(),
                "教练补记请假：" + student.getName() + " " + what + (reason.isEmpty() ? "" : "，原因：" + reason)
                        + (lessonsBack.compareTo(BigDecimal.ZERO) > 0 ? "，退回课时 " + LessonHours.fmt(lessonsBack) : "")
                        + (pointsBack > 0 ? "，退回积分 " + pointsBack : ""));

        LeaveRefundVO refund = new LeaveRefundVO();
        refund.setLessonsBack(lessonsBack);
        refund.setPointsBack(pointsBack);
        return refund;
    }

    /**
     * 消课记录页补记请假（v1.10.0，V1.10.0 需求文档）：在「消课记录」里对自动签到产生的记录直接点请假——
     * 退回当时扣的课时与积分、删除该条消课记录、课次名单改记请假。口径与教练补记请假的
     * 「已下课处理」分支一致（内部复用 {@link #coachLeave}）；手动消课的记录没有课次关联，不支持。
     *
     * @return 提示文案（退回的课时 / 积分），前端直接展示
     */
    @Transactional(rollbackFor = Exception.class)
    public String leaveByRecord(LoginUser op, Long recordId, String reason) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员不能使用该功能");
        }
        ConsumptionRecord r = consumptionMapper.selectById(recordId);
        if (r == null) {
            throw BusinessException.bad("消课记录不存在或已删除");
        }
        // 数据范围：教练仅所带学员，管理侧按分馆（复用学员范围校验）
        studentService.scopeChecked(r.getStudentId(), op);
        if (r.getScheduleLessonId() == null) {
            throw BusinessException.bad("该条记录不是自动签到产生的，无法在此补记请假");
        }
        ScheduleLesson lesson = scheduleService.lessonById(r.getScheduleLessonId());
        if (lesson == null) {
            throw BusinessException.bad("该条记录对应的课次不存在，无法补记请假");
        }
        ScheduleClass c = scheduleService.requireClass(op, lesson.getClassId());
        LeaveRefundVO refund = coachLeave(op, lesson.getClassId(), r.getStudentId(), dtoOf(lesson.getLessonDate(), reason));
        Student s = studentMapper.selectById(r.getStudentId());
        String name = s == null ? "学员" : s.getName();
        StringBuilder msg = new StringBuilder("已为「").append(name).append("」补记请假：")
                .append(ScheduleService.lessonLabel(c, lesson.getLessonDate())).append(" ").append(c.getProject());
        if (refund.getLessonsBack().compareTo(BigDecimal.ZERO) > 0) {
            msg.append("，退回 ").append(LessonHours.fmt(refund.getLessonsBack())).append(" 节课时");
        }
        if (refund.getPointsBack() > 0) {
            msg.append("、退回 ").append(refund.getPointsBack()).append(" 积分");
        }
        msg.append("；该条消课记录已删除");
        return msg.toString();
    }

    // ==================== 内部工具 ====================

    /**
     * 消课签到处记请假（v1.9.0，V9.0 需求文档）：管理端在「消课签到」页给学员记当天请假，
     * 不用逐个进课程详情。对该学员今天要上的每一节课（固定班 + 约课）应用与教练补记请假
     * （coachLeave）相同的口径：未下课处理的记待处理请假/取消约课，已被自动签到的退课时、
     * 退积分、删消课记录。今天没有课次的学员报错提示，不产生任何数据；个别课次的冲突
     * （已请过假、这周约到了别的班）只跳过那一节，不影响其余课次。
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentLeaveResultVO leaveStudentToday(LoginUser op, Long studentId, String reason) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员不能使用该功能");
        }
        Student student = studentService.scopeChecked(studentId, op);
        LocalDate d = LocalDate.now();
        Set<Long> classIds = new LinkedHashSet<>();
        for (Long id : scheduleService.fixedClassIdsOf(studentId)) {
            ScheduleClass c = classMapper.selectById(id);
            // occursOn 含周几 + 生效期（validFrom/validUntil）：生效日期还没到的班今天没有课，不算
            if (c != null && Integer.valueOf(1).equals(c.getStatus()) && ScheduleService.occursOn(c, d)) {
                classIds.add(id);
            }
        }
        for (ScheduleBooking b : bookingMapper.selectList(new LambdaQueryWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getStudentId, studentId)
                .eq(ScheduleBooking::getLessonDate, d)
                .in(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED, ScheduleBooking.STATUS_WAITING))) {
            classIds.add(b.getToClassId());
        }
        if (classIds.isEmpty()) {
            throw BusinessException.bad(student.getName() + " 今天没有课程安排，无需请假");
        }
        StudentLeaveResultVO vo = new StudentLeaveResultVO();
        for (Long classId : classIds) {
            ScheduleClass c = classMapper.selectById(classId);
            String label = ScheduleService.lessonLabel(c, d) + " " + c.getProject();
            try {
                coachLeave(op, classId, studentId, dtoOf(d, reason));
                vo.getHandled().add(label);
            } catch (BusinessException e) {
                vo.getSkipped().add(label + "：" + e.getMessage());
            }
        }
        return vo;
    }

    private CoachLeaveDTO dtoOf(LocalDate d, String reason) {
        CoachLeaveDTO dto = new CoachLeaveDTO();
        dto.setDate(d);
        dto.setReason(reason);
        return dto;
    }

    private void cancel(LoginUser op, Student student, ScheduleClass c, ScheduleBooking b, String action) {
        // 行锁读到的可能是刚被候补补进 / 已结束的那一行，以加锁后的状态为准
        ScheduleBooking current = bookingMapper.selectById(b.getId());
        if (current == null || !(ScheduleBooking.STATUS_BOOKED.equals(current.getStatus())
                || ScheduleBooking.STATUS_WAITING.equals(current.getStatus()))) {
            throw BusinessException.bad("这节约课已经结束或已取消");
        }
        // v1.10.0：当天的课在自动签到处理完之前都可取消（学员端当天内可请假 / 取消约课）；
        // 处理完的课次已经按当时名单记档，联系教练或馆长处理
        if (scheduleService.lessonProcessed(c.getId(), current.getLessonDate())) {
            throw BusinessException.bad("这节课已经结束签到，无法" + action + "，请联系教练或馆长处理");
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
