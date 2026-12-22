package com.gym.lesson.controller;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.CreateAccountDTO;
import com.gym.lesson.dto.PasswordConfirmDTO;
import com.gym.lesson.dto.ResetPasswordDTO;
import com.gym.lesson.dto.UpdateAccountDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.AuthService;
import com.gym.lesson.service.SysUserService;
import com.gym.lesson.vo.AccountDeleteResultVO;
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

/**
 * 账号管理（PRD FR-13）：超管建分馆长；分馆长/超管启停教练、学员账号与重置密码。
 * v1.2.0 起：教练账号在「教练管理」创建，学员账号随新增学员自动开通（账号=姓名），都不走这里。
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final SysUserService userService;
    private final AuthService authService;
    private final Auth auth;

    /** 账号分页列表（分馆长只见教练/学员；keyword 模糊匹配姓名/账号） */
    @GetMapping
    public Result<PageResult<AccountVO>> list(@RequestParam(required = false) String role,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(defaultValue = "1") long pageNum,
                                               @RequestParam(defaultValue = "20") long pageSize) {
        LoginUser op = auth.requireManager();
        return Result.ok(userService.listAccounts(op, role, keyword, pageNum, pageSize));
    }

    /**
     * 创建分馆长账号（仅超管）。登录名为手机号；密码留空则使用默认初始密码 123456（响应仅返回一次）。
     * v1.5.0：branchId 指定这个分馆长管理哪个分馆，登录后只看该分馆的数据；不传取超管的分馆。
     */
    @PostMapping
    public Result<CreatedAccountVO> create(@Valid @RequestBody CreateAccountDTO dto) {
        LoginUser op = auth.requireSuper();
        String pwd = userService.createBranchAdmin(op, dto.getUsername(), dto.getRealName(), dto.getPassword(),
                dto.getBranchId());
        CreatedAccountVO vo = new CreatedAccountVO();
        vo.setUsername(dto.getUsername());
        vo.setRealName(dto.getRealName());
        vo.setRole(RoleConst.BRANCH_ADMIN);
        vo.setInitialPassword(pwd);
        return Result.ok(vo);
    }

    /** 更新账号（启停/姓名） */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody UpdateAccountDTO dto) {
        LoginUser op = auth.requireManager();
        userService.updateAccount(op, id, dto.getStatus(), dto.getRealName(), dto.getUsername());
        return Result.ok();
    }

    /**
     * 删除账号（v1.4.0，仅超管，需超管登录密码确认）：教练账号会释放名下全部学员，学员账号只收回登录。
     * 「停用」功能保留不变；请求体缺密码时由服务层给出中文提示。
     */
    @PostMapping("/{id}/delete")
    public Result<AccountDeleteResultVO> delete(@PathVariable Long id,
                                                @RequestBody(required = false) PasswordConfirmDTO dto) {
        LoginUser op = auth.requireSuper();
        return Result.ok(userService.deleteAccount(op, id, dto == null ? null : dto.getPassword()));
    }

    /**
     * 重置密码（权限矩阵见 AuthService）：学员账号统一重置为 123，其余角色由前端传入 ≥6 位新密码。
     */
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
