package com.gym.lesson.controller;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.BookingDTO;
import com.gym.lesson.dto.LeaveDTO;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ConfigService;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.PointService;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.BookingOptionVO;
import com.gym.lesson.vo.BookingResultVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.MeCourseVO;
import com.gym.lesson.vo.MeProfileVO;
import com.gym.lesson.vo.PointLogVO;
import com.gym.lesson.vo.RenewalVO;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学员端「我的」接口（PRD 4.11 / 附录 A）：只允许学员角色，且只返回本人数据 */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

    /** 课程内容往后看的天数（含今天）：一周一个循环，够看出每周固定的上课时间 */
    private static final int ME_SCHEDULE_DAYS = 7;
    /** 约课最多提前一周：今天到第 7 天，共 8 天 */
    private static final int BOOKING_DAYS = 8;

    private final Auth auth;
    private final StudentService studentService;
    private final ConsumptionService consumptionService;
    private final PointService pointService;
    private final ConfigService configService;
    private final ScheduleService scheduleService;
    private final ScheduleBookingService scheduleBookingService;

    /** 本人基本信息 + 剩余课时 + 预警标记 + 积分余额 */
    @GetMapping("/profile")
    public Result<MeProfileVO> profile() {
        LoginUser op = me();
        Student s = studentService.scopeChecked(op.getStudentId(), op);
        return Result.ok(MeProfileVO.from(s,
                configService.lowLessonThreshold(), configService.nearExpireDays()));
    }

    /** 本人消课记录（分页；服务层强制限定本人） */
    @GetMapping("/consumptions")
    public Result<PageResult<ConsumptionVO>> consumptions(RecordQueryDTO query) {
        LoginUser op = me();
        return Result.ok(consumptionService.page(query, op));
    }

    /** 本人续费记录 */
    @GetMapping("/renewals")
    public Result<List<RenewalVO>> renewals() {
        LoginUser op = me();
        return Result.ok(studentService.renewals(op.getStudentId(), op));
    }

    /** 本人积分流水（PRD FR-15；分页倒序） */
    @GetMapping("/point-logs")
    public Result<PageResult<PointLogVO>> pointLogs(PageParam query) {
        LoginUser op = me();
        return Result.ok(pointService.pageLogs(op.getStudentId(), query, op));
    }

    /** 课程内容（v1.5.0 重做）：本人今天起 7 天内要上的课——周几、时间、课程类型、教练、本次课程奖励积分，及请假 / 取消约课入口 */
    @GetMapping("/schedule")
    public Result<List<MeCourseVO>> schedule() {
        LoginUser op = me();
        Student s = studentService.scopeChecked(op.getStudentId(), op);
        return Result.ok(scheduleService.upcomingOfStudent(s, ME_SCHEDULE_DAYS));
    }

    /** 约课：本人所在分馆今天起 7 天内的每一节课及名额（满了可以候补） */
    @GetMapping("/booking-options")
    public Result<List<BookingOptionVO>> bookingOptions() {
        LoginUser op = me();
        Student s = studentService.scopeChecked(op.getStudentId(), op);
        return Result.ok(scheduleService.bookingOptions(s, BOOKING_DAYS));
    }

    /** 约课（班级已满时传 waitlistOk=true 进入候补） */
    @PostMapping("/bookings")
    public Result<BookingResultVO> book(@Valid @RequestBody BookingDTO dto) {
        LoginUser op = me();
        return Result.ok(scheduleBookingService.book(op, dto));
    }

    /** 取消约课 / 候补 */
    @DeleteMapping("/bookings/{id}")
    public Result<Void> cancelBooking(@PathVariable Long id) {
        scheduleBookingService.cancelBooking(me(), id);
        return Result.ok();
    }

    /** 请假：这节课不自动签到 */
    @PostMapping("/leaves")
    public Result<Void> leave(@Valid @RequestBody LeaveDTO dto) {
        scheduleBookingService.leave(me(), dto);
        return Result.ok();
    }

    /** 学员端只对学员角色开放；学员 ID 一律取自登录态，接口不接受任何「看别人」的入参 */
    private LoginUser me() {
        LoginUser op = auth.current();
        if (!RoleConst.STUDENT.equals(op.getRole()) || op.getStudentId() == null) {
            throw BusinessException.forbidden("仅学员账号可使用学员端功能");
        }
        return op;
    }
}
