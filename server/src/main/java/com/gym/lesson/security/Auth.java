package com.gym.lesson.security;

import cn.dev33.satoken.stp.StpUtil;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 登录上下文工具：从 Sa-Token 会话取当前用户；会话丢失时回源数据库重建。
 * 角色门槛方法抛出业务异常，由全局异常处理器转统一响应。
 */
@Component
@RequiredArgsConstructor
public class Auth {

    private static final String SESSION_KEY = "loginUser";

    private final SysUserMapper userMapper;

    /** 当前登录用户（未登录抛 401 语义业务异常） */
    public LoginUser current() {
        if (!StpUtil.isLogin()) {
            throw unauthorized();
        }
        Object cached = StpUtil.getSession().get(SESSION_KEY);
        if (cached instanceof LoginUser lu) {
            return lu;
        }
        // 会话缓存丢失：回源重建（账号被停用/删除时抛出登录失效）
        SysUser u = userMapper.selectById(StpUtil.getLoginIdAsLong());
        if (u == null || u.getStatus() == 0 || (u.getIsDeleted() != null && u.getIsDeleted() == 1)) {
            StpUtil.logout();
            throw unauthorized();
        }
        LoginUser lu = toLoginUser(u);
        StpUtil.getSession().set(SESSION_KEY, lu);
        return lu;
    }

    /** 登录成功后缓存快照 */
    public void cache(SysUser u) {
        StpUtil.login(u.getId());
        StpUtil.getSession().set(SESSION_KEY, toLoginUser(u));
    }

    public LoginUser toLoginUser(SysUser u) {
        LoginUser lu = new LoginUser();
        lu.setId(u.getId());
        lu.setRole(u.getRole());
        lu.setBranchId(u.getBranchId());
        lu.setCoachId(u.getCoachId());
        lu.setStudentId(u.getStudentId());
        lu.setRealName(u.getRealName());
        lu.setUsername(u.getUsername());
        return lu;
    }

    /** 要求管理侧角色（分馆长/超管），否则 403 */
    public LoginUser requireManager() {
        LoginUser u = current();
        if (!RoleConst.isManager(u.getRole())) {
            throw BusinessException.forbidden("无权限执行该操作，请联系馆长");
        }
        return u;
    }

    /** 要求超级管理员，否则 403 */
    public LoginUser requireSuper() {
        LoginUser u = current();
        if (!RoleConst.SUPER_ADMIN.equals(u.getRole())) {
            throw BusinessException.forbidden("仅超级管理员可执行该操作");
        }
        return u;
    }

    /** 未登录专用异常（401 语义） */
    public static BusinessException unauthorized() {
        return new BusinessException(401, "未登录或会话已过期，请重新登录");
    }
}
