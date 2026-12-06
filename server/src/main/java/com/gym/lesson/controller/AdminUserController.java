package com.gym.lesson.controller;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.CreateAccountDTO;
import com.gym.lesson.dto.ResetPasswordDTO;
import com.gym.lesson.dto.UpdateAccountDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.AuthService;
import com.gym.lesson.service.SysUserService;
import com.gym.lesson.vo.AccountVO;
import com.gym.lesson.vo.CreatedAccountVO;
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

/** 账号管理（PRD FR-13）：超管建分管长；分管长建学员账号；启停/重置密码 */
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final SysUserService userService;
    private final AuthService authService;
    private final Auth auth;

    /** 账号分页列表（分管长只见教练/学员；keyword 模糊匹配姓名/手机号） */
    @GetMapping
    public Result<PageResult<AccountVO>> list(@RequestParam(required = false) String role,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(defaultValue = "1") long pageNum,
                                               @RequestParam(defaultValue = "20") long pageSize) {
        LoginUser op = auth.requireManager();
        return Result.ok(userService.listAccounts(op, role, keyword, pageNum, pageSize));
    }

    /**
     * 创建账号：BRANCH_ADMIN 仅超管可建；STUDENT 由分管长/超管建（需绑定学员档案）。
     * 初始密码留空则系统生成（响应仅返回一次）。
     */
    @PostMapping
    public Result<CreatedAccountVO> create(@Valid @RequestBody CreateAccountDTO dto) {
        LoginUser op;
        if (RoleConst.BRANCH_ADMIN.equals(dto.getRole())) {
            op = auth.requireSuper();
        } else {
            op = auth.requireManager();
        }
        String pwd;
        if (RoleConst.BRANCH_ADMIN.equals(dto.getRole())) {
            pwd = userService.createBranchAdmin(op, dto.getUsername(), dto.getRealName(), dto.getPassword());
        } else {
            pwd = userService.createStudentAccount(op, dto.getStudentId(), dto.getUsername());
        }
        CreatedAccountVO vo = new CreatedAccountVO();
        vo.setUsername(dto.getUsername());
        vo.setRealName(dto.getRealName());
        vo.setRole(dto.getRole());
        vo.setInitialPassword(pwd);
        vo.setMustChangePwd(true);
        return Result.ok(vo);
    }

    /** 更新账号（启停/姓名/手机号） */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody UpdateAccountDTO dto) {
        LoginUser op = auth.requireManager();
        userService.updateAccount(op, id, dto.getStatus(), dto.getRealName(),
                dto.getUsername(), Boolean.TRUE.equals(dto.getSyncPhone()));
        return Result.ok();
    }

    /** 重置密码（转发到统一重置逻辑，权限矩阵见 AuthService） */
    @PostMapping("/{id}/reset-password")
    public Result<Void> reset(@PathVariable Long id, @Valid @RequestBody ResetPasswordDTO dto) {
        if (dto.getTargetUserId() != null && !dto.getTargetUserId().equals(id)) {
            throw BusinessException.bad("路径账号与目标账号不一致");
        }
        dto.setTargetUserId(id);
        authService.resetPassword(id, dto.getNewPassword(), auth.current());
        return Result.ok();
    }
}
