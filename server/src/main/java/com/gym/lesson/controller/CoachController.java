package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.CoachUpsertDTO;
import com.gym.lesson.dto.PasswordConfirmDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.CoachService;
import com.gym.lesson.vo.AccountDeleteResultVO;
import com.gym.lesson.vo.CoachVO;
import com.gym.lesson.vo.CreatedAccountVO;
import com.gym.lesson.vo.StudentVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 教练管理（PRD FR-04） */
@RestController
@RequestMapping("/api/v1/coaches")
@RequiredArgsConstructor
public class CoachController {

    private final CoachService coachService;
    private final Auth auth;

    /** 教练列表（管理侧；表单下拉可复用）。branchId 仅超管有效：只看某一个分馆的教练 */
    @GetMapping
    public Result<List<CoachVO>> list(@RequestParam(required = false) Long branchId) {
        LoginUser op = auth.requireManager();
        return Result.ok(coachService.list(op, branchId));
    }

    /** 新建教练（档案 + 自动开通账号，初始密码仅返回一次） */
    @PostMapping
    public Result<CreatedAccountVO> create(@Valid @RequestBody CoachUpsertDTO dto) {
        LoginUser op = auth.requireManager();
        String pwd = coachService.create(op, dto);
        CreatedAccountVO vo = new CreatedAccountVO();
        vo.setUsername(dto.getPhone());
        vo.setRealName(dto.getName());
        vo.setRole("COACH");
        vo.setInitialPassword(pwd);
        return Result.ok(vo);
    }

    /** 编辑教练档案 / 停用启用（status=0 停用并联动停用账号） */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @RequestBody(required = false) CoachUpsertDTO dto,
                               @RequestParam(required = false) Integer status) {
        LoginUser op = auth.requireManager();
        coachService.update(op, id, dto, status);
        return Result.ok();
    }

    /** 教练名下学员（管理侧或教练本人） */
    @GetMapping("/{id}/students")
    public Result<List<StudentVO>> students(@PathVariable Long id) {
        LoginUser op = auth.current();
        return Result.ok(coachService.studentsOfCoach(id, op));
    }

    /**
     * 删除教练账号（v1.4.0，仅超管，需超管登录密码确认）：名下学员全部释放，今日及之后的排课一并取消。
     * 停用/启用仍走 PUT /{id}?status=。实际处理与「账号管理」里的删除是同一份逻辑。
     */
    @PostMapping("/{id}/delete")
    public Result<AccountDeleteResultVO> delete(@PathVariable Long id,
                                                @RequestBody(required = false) PasswordConfirmDTO dto) {
        LoginUser op = auth.requireSuper();
        return Result.ok(coachService.delete(op, id, dto == null ? null : dto.getPassword()));
    }
}
