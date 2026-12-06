package com.gym.lesson.service;

import cn.dev33.satoken.secure.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.AccountVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 账号管理（PRD FR-13）：超管建分管长；分管长建教练/学员账号；开通、停用、重置密码。
 */
@Service
@RequiredArgsConstructor
public class SysUserService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SysUserMapper userMapper;
    private final StudentMapper studentMapper;
    private final OperationLogService logService;

    public PageResult<AccountVO> listAccounts(LoginUser op, String role, String keyword,
                                              long pageNum, long pageSize) {
        // 分管长只能看到本馆教练/学员账号；超管可看全部（分支维度本期单馆）
        LambdaQueryWrapper<SysUser> w = new LambdaQueryWrapper<>();
        if (role != null && !role.isBlank()) {
            w.eq(SysUser::getRole, role);
        }
        if (keyword != null && !keyword.isBlank()) {
            w.and(k -> k.like(SysUser::getRealName, keyword.trim())
                        .or().like(SysUser::getUsername, keyword.trim()));
        }
        if (!RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            w.in(SysUser::getRole, RoleConst.COACH, RoleConst.STUDENT);
        }
        w.orderByDesc(SysUser::getId);
        IPage<SysUser> page = userMapper.selectPage(Page.of(pageNum, pageSize), w);
        List<AccountVO> list = page.getRecords().stream().map(u -> {
            AccountVO v = new AccountVO();
            v.setUserId(u.getId());
            v.setUsername(u.getUsername());
            v.setRealName(u.getRealName());
            v.setRole(u.getRole());
            v.setBranchId(u.getBranchId());
            v.setCoachId(u.getCoachId());
            v.setStudentId(u.getStudentId());
            v.setStatus(u.getStatus());
            v.setMustChangePwd(u.getMustChangePwd() != null && u.getMustChangePwd() == 1);
            v.setLastLoginAt(u.getLastLoginAt());
            v.setCreatedAt(u.getCreatedAt());
            if (u.getStudentId() != null) {
                Student s = studentMapper.selectById(u.getStudentId());
                v.setStudentName(s == null ? null : s.getName());
            }
            return v;
        }).toList();
        return PageResult.of(page.getTotal(), list);
    }

    /** 学员档案 ID → 账号启停状态（开通了账号才有条目） */
    public Map<Long, Integer> accountStatusByStudentIds(List<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .in(SysUser::getStudentId, studentIds)
                .eq(SysUser::getRole, RoleConst.STUDENT));
        return users.stream().collect(Collectors.toMap(SysUser::getStudentId,
                u -> u.getStatus() == null ? 1 : u.getStatus(), (a, b) -> a));
    }

    /** 创建分管长账号（超管） */
    public String createBranchAdmin(LoginUser op, String username, String realName,
                                   String password) {
        return createUser(op, username, realName, RoleConst.BRANCH_ADMIN, null, null, password);
    }

    /** 创建学员账号（分管长/超管），绑定学员档案并回填档案登录手机号 */
    public String createStudentAccount(LoginUser op, Long studentId, String username) {
        Student s = studentMapper.selectById(studentId);
        if (s == null || s.getIsArchived() == 1) {
            throw BusinessException.bad("学员不存在或已归档");
        }
        if (s.getAccountPhone() != null && !s.getAccountPhone().isBlank()) {
            throw BusinessException.bad("该学员已绑定账号：" + s.getAccountPhone());
        }
        String pwd = createUser(op, username, s.getName(), RoleConst.STUDENT, null, studentId, null);
        // 回填学员档案的登录手机号
        Student patch = new Student();
        patch.setId(studentId);
        patch.setAccountPhone(username);
        studentMapper.updateById(patch);
        return pwd;
    }

    /** 创建教练账号（教练管理模块复用） */
    public String createCoachAccount(LoginUser op, String username, String realName, Long coachId) {
        return createUser(op, username, realName, RoleConst.COACH, coachId, null, null);
    }

    private String createUser(LoginUser op, String username, String realName, String role,
                               Long coachId, Long studentId, String password) {
        assertUsernameFree(username);
        String pwd = (password == null || password.isBlank()) ? randomPassword() : password;
        if (pwd.length() < 6) {
            throw BusinessException.bad("初始密码长度至少 6 位");
        }
        SysUser u = new SysUser();
        u.setUsername(username);
        u.setRealName(realName);
        u.setRole(role);
        u.setCoachId(coachId);
        u.setStudentId(studentId);
        u.setBranchId(op.getBranchId() == null ? 1L : op.getBranchId());
        u.setStatus(1);
        u.setMustChangePwd(1);
        u.setLoginFailCnt(0);
        u.setPassword(BCrypt.hashpw(pwd, BCrypt.gensalt()));
        userMapper.insert(u);
        logService.record(op, "USER_CREATE", realName,
                "创建" + roleName(role) + "账号：" + username);
        return pwd;
    }

    /** 更新账号：启用/停用、姓名、手机号（同步学员档案联系电话可选） */
    public void updateAccount(LoginUser op, Long id, Integer status, String realName,
                              String username, Boolean syncPhone) {
        SysUser u = userMapper.selectById(id);
        if (u == null) {
            throw BusinessException.bad("账号不存在");
        }
        assertUpdatePermission(op, u);
        SysUser patch = new SysUser();
        patch.setId(id);
        if (status != null) patch.setStatus(status);
        if (realName != null && !realName.isBlank()) patch.setRealName(realName);
        if (username != null && !username.isBlank()) {
            if (!username.equals(u.getUsername())) {
                assertUsernameFree(username);
                patch.setUsername(username);
            }
        }
        userMapper.updateById(patch);
        // 学员账号同步档案联系电话
        if (Boolean.TRUE.equals(syncPhone) && RoleConst.STUDENT.equals(u.getRole())
                && u.getStudentId() != null && username != null && !username.isBlank()) {
            Student sp = new Student();
            sp.setId(u.getStudentId());
            sp.setAccountPhone(username);
            studentMapper.updateById(sp);
        }
        logService.record(op, "USER_UPDATE", u.getRealName(),
                (status != null ? ("状态→" + (status == 1 ? "启用" : "停用") + "，") : "")
                        + "账号：" + u.getUsername());
    }

    /** 停用教练账号时同步停用教练档案（教练管理用） */
    public void setAccountStatus(LoginUser op, SysUser u, int status) {
        SysUser patch = new SysUser();
        patch.setId(u.getId());
        patch.setStatus(status);
        userMapper.updateById(patch);
    }

    public SysUser getByUsername(String username) {
        return userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username));
    }

    public void assertUsernameFree(String username) {
        Long cnt = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username));
        if (cnt != null && cnt > 0) {
            throw BusinessException.bad("该手机号已被使用：" + username);
        }
    }

    /** 权限矩阵：分管长不可改分管长/超管账号 */
    private void assertUpdatePermission(LoginUser op, SysUser target) {
        if (RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            return;
        }
        if (RoleConst.BRANCH_ADMIN.equals(target.getRole())
                || RoleConst.SUPER_ADMIN.equals(target.getRole())) {
            throw BusinessException.forbidden("无权操作该账号");
        }
    }

    public String randomPassword() {
        String chars = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private String roleName(String role) {
        return switch (role) {
            case RoleConst.SUPER_ADMIN -> "超级管理员";
            case RoleConst.BRANCH_ADMIN -> "分管长";
            case RoleConst.COACH -> "教练";
            default -> "学员";
        };
    }
}
