package com.gym.lesson.controller;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ConfigService;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.PointService;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.MeCourseVO;
import com.gym.lesson.vo.MeProfileVO;
import com.gym.lesson.vo.PointLogVO;
import com.gym.lesson.vo.RenewalVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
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

    private final Auth auth;
    private final StudentService studentService;
    private final ConsumptionService consumptionService;
    private final PointService pointService;
    private final ConfigService configService;
    private final ScheduleService scheduleService;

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

    /**
     * 课程内容（v1.4.0，PRD 4.11）：本人今天起 7 天内的排课——几点到几点、课程类型、所属教练、
     * 本次课程奖励的积分（每日首次签到消课的额度，取当前配置）。学员 ID 取自登录态。
     */
    @GetMapping("/schedule")
    public Result<List<MeCourseVO>> schedule() {
        LoginUser op = me();
        Student s = studentService.scopeChecked(op.getStudentId(), op);
        return Result.ok(scheduleService.upcomingOfStudent(s, ME_SCHEDULE_DAYS));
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
