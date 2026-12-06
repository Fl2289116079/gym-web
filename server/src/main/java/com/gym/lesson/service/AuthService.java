package com.gym.lesson.service;

import cn.dev33.satoken.secure.BCrypt;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.ChangePasswordDTO;
import com.gym.lesson.dto.LoginDTO;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.LoginVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 登录与认证（PRD FR-01）：
 * 连续失败 5 次锁定 15 分钟；首登强制改密；BCrypt 存储。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int MAX_FAIL = 5;
    private static final int LOCK_MINUTES = 15;

    private final SysUserMapper userMapper;
    private final Auth auth;
    private final OperationLogService logService;

    public LoginVO login(LoginDTO dto) {
        SysUser u = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, dto.getUsername()));
        // 用户不存在与密码错误统一提示，不泄露账号是否存在
        if (u == null || !BCrypt.checkpw(dto.getPassword(), u.getPassword())) {
            if (u != null) {
                recordFail(u);
            }
            throw BusinessException.bad("手机号或密码错误");
        }
        if (u.getStatus() == 0) {
            throw BusinessException.bad("账号已停用，请联系馆长");
        }
        if (u.getLockedUntil() != null && u.getLockedUntil().isAfter(LocalDateTime.now())) {
            long minutes = Math.max(1, Duration.between(LocalDateTime.now(), u.getLockedUntil()).toMinutes() + 1);
            throw BusinessException.bad("账号已锁定，请 " + minutes + " 分钟后再试");
        }
        // 登录成功：清零失败计数，刷新最后登录时间
        SysUser patch = new SysUser();
        patch.setId(u.getId());
        patch.setLoginFailCnt(0);
        patch.setLockedUntil(null);
        patch.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(patch);

        auth.cache(u);
        logService.recordLoginUser(u, "LOGIN", u.getRealName(), "登录成功");

        LoginVO vo = new LoginVO();
        vo.setToken(StpUtil.getTokenValue());
        vo.setRole(u.getRole());
        vo.setRealName(u.getRealName());
        vo.setUserId(u.getId());
        vo.setMustChangePwd(u.getMustChangePwd() != null && u.getMustChangePwd() == 1);
        return vo;
    }

    /** 失败计数：满 5 次锁定 15 分钟并清零计数 */
    private void recordFail(SysUser u) {
        int fails = (u.getLoginFailCnt() == null ? 0 : u.getLoginFailCnt()) + 1;
        SysUser patch = new SysUser();
        patch.setId(u.getId());
        if (fails >= MAX_FAIL) {
            patch.setLoginFailCnt(0);
            patch.setLockedUntil(LocalDateTime.now().plusMinutes(LOCK_MINUTES));
            logService.recordLoginUser(u, "LOGIN_LOCKED", u.getUsername(),
                    "连续 " + MAX_FAIL + " 次密码错误，锁定 15 分钟");
        } else {
            patch.setLoginFailCnt(fails);
        }
        userMapper.updateById(patch);
    }

    public void logout() {
        if (StpUtil.isLogin()) {
            LoginUser lu = auth.current();
            logService.record(lu, "LOGOUT", lu.getRealName(), "退出登录");
        }
        StpUtil.logout();
    }

    /** 修改本人密码：校验旧密码，完成后取消强制改密标记 */
    public void changePassword(ChangePasswordDTO dto) {
        LoginUser lu = auth.current();
        if (!dto.getNewPassword().equals(dto.getConfirmPassword())) {
            throw BusinessException.bad("两次输入的新密码不一致");
        }
        SysUser u = userMapper.selectById(lu.getId());
        if (u == null || !BCrypt.checkpw(dto.getOldPassword(), u.getPassword())) {
            throw BusinessException.bad("原密码不正确");
        }
        applyPassword(u, dto.getNewPassword(), false);
    }

    /** 写入新密码（encode + 取消/设置强制改密标记） */
    public void applyPassword(SysUser u, String newPwd, boolean mustChangeAfter) {
        if (newPwd == null || newPwd.length() < 6) {
            throw BusinessException.bad("密码长度至少 6 位");
        }
        SysUser patch = new SysUser();
        patch.setId(u.getId());
        patch.setPassword(BCrypt.hashpw(newPwd, BCrypt.gensalt()));
        patch.setMustChangePwd(mustChangeAfter ? 1 : 0);
        userMapper.updateById(patch);
    }

    /**
     * 重置他人密码（PRD 权限矩阵）：超管可重置分管长/教练/学员；分管长可重置教练/学员。
     */
    public void resetPassword(Long targetUserId, String newPassword, LoginUser operator) {
        SysUser target = userMapper.selectById(targetUserId);
        if (target == null) {
            throw BusinessException.bad("目标账号不存在");
        }
        boolean opSuper = RoleConst.SUPER_ADMIN.equals(operator.getRole());
        boolean targetAdmin = RoleConst.BRANCH_ADMIN.equals(target.getRole());
        if (!opSuper && targetAdmin) {
            throw BusinessException.forbidden("仅超级管理员可重置分管长密码");
        }
        applyPassword(target, newPassword, true);
        logService.record(operator, "RESET_PASSWORD", target.getRealName(),
                "重置账号密码：" + target.getUsername());
    }
}
