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
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.ConsumptionVO;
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

    private final Auth auth;
    private final StudentService studentService;
    private final ConsumptionService consumptionService;
    private final PointService pointService;
    private final ConfigService configService;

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

    /** 学员端只对学员角色开放；学员 ID 一律取自登录态，接口不接受任何「看别人」的入参 */
    private LoginUser me() {
        LoginUser op = auth.current();
        if (!RoleConst.STUDENT.equals(op.getRole()) || op.getStudentId() == null) {
            throw BusinessException.forbidden("仅学员账号可使用学员端功能");
        }
        return op;
    }
}
