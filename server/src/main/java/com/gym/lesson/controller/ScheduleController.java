package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.CoachLeaveDTO;
import com.gym.lesson.dto.ScheduleClassDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.vo.ClassRosterVO;
import com.gym.lesson.vo.ScheduleClassVO;
import com.gym.lesson.vo.TimetableVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 排课（v1.5.0，PRD 4.14 FR-16）：每周循环的班级、周课表、课程详情。
 * 教练只看 / 只排自己的班；分馆长看本馆全部教练的课程总表，或按 coachId 只看某位教练。
 */
@RestController
@RequestMapping("/api/v1/schedule")
@RequiredArgsConstructor
public class ScheduleController {

    private final ScheduleService scheduleService;
    private final ScheduleBookingService scheduleBookingService;
    private final Auth auth;

    /** 班级下拉（新增 / 编辑学员的「课程时间」等）：默认只取启用中的；includeDisabled=true 连已停用的一起返回。branchId 仅超管有效 */
    @GetMapping("/options")
    public Result<List<ScheduleClassVO>> options(@RequestParam(required = false) Long branchId,
                                                 @RequestParam(required = false) Boolean includeDisabled) {
        return Result.ok(scheduleService.options(auth.current(), branchId, Boolean.TRUE.equals(includeDisabled)));
    }

    /** 周课表：date 是这一周里的任意一天（默认今天）；管理侧不传 coachId 即课程总表 */
    @GetMapping("/timetable")
    public Result<TimetableVO> timetable(
            @RequestParam(required = false) Long coachId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(scheduleService.timetable(auth.current(), coachId, date));
    }

    /** 单个班级（含固定学员名单）：排课页点课表格子后的班级面板用 */
    @GetMapping("/{id}")
    public Result<ScheduleClassVO> get(@PathVariable Long id) {
        return Result.ok(scheduleService.get(auth.current(), id));
    }

    /** 课程详情：某班某天的一节课与逐人签到情况（date 默认今天） */
    @GetMapping("/{id}/roster")
    public Result<ClassRosterVO> roster(
            @PathVariable Long id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(scheduleService.roster(auth.current(), id, date));
    }

    /** 新增排课：选教练、周几、上课时间、课程类型（、最高人数、学员） */
    @PostMapping
    public Result<ScheduleClassVO> create(@Valid @RequestBody ScheduleClassDTO dto) {
        return Result.ok(scheduleService.create(auth.current(), dto));
    }

    /** 修改班级：只传要改的字段（含启停）。这里不加 @Valid——课程类型、周几、时间没传表示不改，由 Service 并入原值后校验 */
    @PutMapping("/{id}")
    public Result<ScheduleClassVO> update(@PathVariable Long id, @RequestBody ScheduleClassDTO dto) {
        return Result.ok(scheduleService.update(auth.current(), id, dto));
    }

    /** 删除班级（已上的课次与消课记录保留） */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        scheduleService.delete(auth.current(), id);
        return Result.ok();
    }

    /** 给班级加固定学员 */
    @PostMapping("/{id}/students")
    public Result<ScheduleClassVO> addStudents(@PathVariable Long id, @RequestBody ScheduleClassDTO dto) {
        return Result.ok(scheduleService.addStudents(auth.current(), id, dto.getStudentIds()));
    }

    /** 把学员移出班级 */
    @DeleteMapping("/{id}/students/{studentId}")
    public Result<Void> removeStudent(@PathVariable Long id, @PathVariable Long studentId) {
        scheduleService.removeStudent(auth.current(), id, studentId);
        return Result.ok();
    }

    /** 教练补记请假（v1.7.0，V7.0 需求文档）：时间不限，已自动签到的那节退回课时与积分 */
    @PostMapping("/{id}/students/{studentId}/leave")
    public Result<Void> coachLeave(@PathVariable Long id, @PathVariable Long studentId,
                                   @Valid @RequestBody CoachLeaveDTO dto) {
        scheduleBookingService.coachLeave(auth.current(), id, studentId, dto);
        return Result.ok();
    }
}
