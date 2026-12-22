package com.gym.lesson.controller;

import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.AdjustDTO;
import com.gym.lesson.dto.AssignCoachDTO;
import com.gym.lesson.dto.StudentClassesDTO;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.dto.PointAddDTO;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.dto.StudentLeaveDTO;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.dto.StudentUpsertDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.PointService;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.AdjustLogVO;
import com.gym.lesson.vo.AdjustResultVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.CreatedAccountVO;
import com.gym.lesson.vo.PointLogVO;
import com.gym.lesson.vo.PointResultVO;
import com.gym.lesson.vo.RenewResultVO;
import com.gym.lesson.vo.RenewalVO;
import com.gym.lesson.vo.StudentClassVO;
import com.gym.lesson.vo.StudentLeaveResultVO;
import com.gym.lesson.vo.StudentDetailVO;
import com.gym.lesson.vo.StudentVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学员管理（PRD FR-03/05/06 + 账号开通 + 积分 FR-15） */
@RestController
@RequestMapping("/api/v1/students")
@RequiredArgsConstructor
public class StudentController {

    private final StudentService studentService;
    private final ConsumptionService consumptionService;
    private final PointService pointService;
    private final ScheduleBookingService scheduleBookingService;
    private final Auth auth;

    /** 分页查询（项目/关键字/仅预警筛选；教练自动限定所带学员） */
    @GetMapping
    public Result<PageResult<StudentVO>> page(StudentQueryDTO query) {
        LoginUser op = auth.current();
        return Result.ok(studentService.page(query, op));
    }

    /**
     * 新增学员（分馆长/超管/教练）：同时自动开通学员端账号——账号=姓名（重名自动加序号）、初始密码 123。
     * 实际账号名见学员列表「学员账号」列。
     */
    @PostMapping
    public Result<Long> create(@Valid @RequestBody StudentUpsertDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(studentService.create(op, dto));
    }

    /** 学员详情（档案 + 续费历史 + 最近消课 + 调整留痕；数据范围校验） */
    @GetMapping("/{id}")
    public Result<StudentDetailVO> detail(@PathVariable Long id) {
        LoginUser op = auth.current();
        return Result.ok(studentService.detail(id, op));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody StudentUpsertDTO dto) {
        LoginUser op = auth.current();
        studentService.update(op, id, dto);
        return Result.ok();
    }

    /** 删除 = 归档（逻辑删除，历史记录完整保留） */
    @DeleteMapping("/{id}")
    public Result<Void> archive(@PathVariable Long id) {
        LoginUser op = auth.current();
        studentService.archive(op, id);
        return Result.ok();
    }

    /** 续费（事务：加课时 + 更新到期 + 留痕；不限次学员只延长有效期） */
    @PostMapping("/{id}/renew")
    public Result<RenewResultVO> renew(@PathVariable Long id, @Valid @RequestBody RenewDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(studentService.renew(op, id, dto));
    }

    /**
     * 设置学员的固定班级（v1.5.0「课程时间」）：整组覆盖。教练可改自己所带学员的，分馆长 / 超管可改本馆学员的。
     * 班级已满或已停用时后端拦截并提示。
     */
    @PutMapping("/{id}/classes")
    public Result<List<StudentClassVO>> setClasses(@PathVariable Long id,
                                                   @Valid @RequestBody StudentClassesDTO dto) {
        LoginUser op = auth.current();
        studentService.setClasses(op, id, dto.getClassIds());
        return Result.ok(studentService.toVOs(List.of(studentService.scopeChecked(id, op))).get(0).getClasses());
    }

    /** 续费历史 */
    @GetMapping("/{id}/renewals")
    public Result<List<RenewalVO>> renewals(@PathVariable Long id) {
        LoginUser op = auth.current();
        return Result.ok(studentService.renewals(id, op));
    }

    /** 学员消课记录（详情抽屉用，最近 200 条倒序；数据范围校验同详情） */
    @GetMapping("/{id}/consumptions")
    public Result<List<ConsumptionVO>> consumptions(@PathVariable Long id) {
        LoginUser op = auth.current();
        consumptionService.scopeCheckedStudent(id, op);
        RecordQueryDTO q = new RecordQueryDTO();
        q.setStudentId(id);
        q.setPageNum(1);
        q.setPageSize(200);
        return Result.ok(consumptionService.page(q, op).getList());
    }

    /** 课时调整（原因必填、留痕、禁负数；不限次学员不可调整） */
    @PostMapping("/{id}/adjust")
    public Result<AdjustResultVO> adjust(@PathVariable Long id, @Valid @RequestBody AdjustDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(studentService.adjust(op, id, dto));
    }

    /** 课时调整留痕 */
    @GetMapping("/{id}/adjust-logs")
    public Result<List<AdjustLogVO>> adjustLogs(@PathVariable Long id) {
        LoginUser op = auth.current();
        return Result.ok(studentService.adjustLogs(id, op));
    }

    /**
     * 消课签到处给学员记当天请假（v1.9.0，V9.0 需求文档）：与课程详情「补记请假」同口径——
     * 未下课的课次记待处理请假/取消约课，已被自动签到的退课时、退积分、删消课记录；
     * 今天没有课次的学员报错提示。
     */
    @PostMapping("/{id}/leave-today")
    public Result<StudentLeaveResultVO> leaveToday(@PathVariable Long id,
                                                   @Valid @RequestBody(required = false) StudentLeaveDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(scheduleBookingService.leaveStudentToday(op, id, dto == null ? null : dto.getReason()));
    }

    /** 增加积分（PRD FR-15：写流水 + 操作日志；教练仅所带学员，学员 403） */
    @PostMapping("/{id}/points/add")
    public Result<PointResultVO> addPoints(@PathVariable Long id, @Valid @RequestBody PointAddDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(pointService.addManual(op, id, dto));
    }

    /** 扣减积分（v1.2.0：余额不足时拒绝；权限同增加） */
    @PostMapping("/{id}/points/deduct")
    public Result<PointResultVO> deductPoints(@PathVariable Long id, @Valid @RequestBody PointAddDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(pointService.deductManual(op, id, dto));
    }

    /** 积分流水（分页倒序；数据范围校验同详情） */
    @GetMapping("/{id}/point-logs")
    public Result<PageResult<PointLogVO>> pointLogs(@PathVariable Long id, PageParam query) {
        LoginUser op = auth.current();
        return Result.ok(pointService.pageLogs(id, query, op));
    }

    /**
     * 批量指派教练（v1.4.0 起为累加式）：学员原有归属不变，这名教练加入归属集合；已在名下的学员跳过。
     * 返回本次新增归属的学员数。
     */
    @PostMapping("/assign-coach")
    public Result<Integer> assignCoach(@Valid @RequestBody AssignCoachDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(studentService.assignCoach(op, dto.getStudentIds(), dto.getCoachId()));
    }

    /**
     * 批量取消教练归属（v1.4.0，学员指派弹窗取消勾选）。学员移除后必须至少还有一名所属教练，
     * 否则整批不动并提示先指派新教练。
     */
    @PostMapping("/unassign-coach")
    public Result<Integer> unassignCoach(@Valid @RequestBody AssignCoachDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(studentService.unassignCoach(op, dto.getStudentIds(), dto.getCoachId()));
    }

    /**
     * 为存量学员开通学员端账号（账号=姓名，初始密码 123）。v1.2.0 起新增学员时已自动开通，
     * 本接口只用于此前没有账号的老学员；已开通的会提示现有账号。
     */
    @PostMapping("/{id}/account")
    public Result<CreatedAccountVO> openAccount(@PathVariable Long id) {
        LoginUser op = auth.current();
        return Result.ok(studentService.openAccount(op, id));
    }
}
