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
import com.gym.lesson.vo.CreatedAccountVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 账号管理（PRD FR-13）：超管建分馆长；教练账号由教练管理创建；学员账号随学员档案自动开通；
 * 启停、重置密码。
 *
 * 账号规则（PRD 3.3，v1.2.0 起变更）：
 * - 分馆长 / 教练 / 超管：登录名为手机号，初始密码默认 123456，密码 ≥6 位；
 * - 学员：登录名为姓名（重名自动加序号：张伟、张伟2、张伟3…），初始密码统一 123。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysUserService {

    /** 管理侧新建账号未指定密码时的初始密码（PRD 6.5.6 规则 2：全馆统一默认值，便于线下告知） */
    public static final String DEFAULT_INITIAL_PASSWORD = "123456";

    /** 学员账号的统一密码（PRD 3.3 规则 1，v1.2.0）：学员端只读，仅用于家长查看本人信息 */
    public static final String STUDENT_DEFAULT_PASSWORD = "123";

    /** 重名序号上限：同名学员超过 99 个时不再自动编号 */
    private static final int MAX_NAME_SUFFIX = 99;

    /** sys_config 标记：v1.2.0 学员账号规则的存量对齐已完成（新版首次启动时执行一次，见 InitDataRunner） */
    public static final String KEY_STUDENT_ACCOUNT_RULE_ALIGNED = "STUDENT_ACCOUNT_NAME_RULE_ALIGNED";

    private final SysUserMapper userMapper;
    private final StudentMapper studentMapper;
    private final OperationLogService logService;

    public PageResult<AccountVO> listAccounts(LoginUser op, String role, String keyword,
                                              long pageNum, long pageSize) {
        // 分馆长只能看到本馆教练/学员账号；超管可看全部（分支维度本期单馆）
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

    // ==================== 学员账号（姓名即账号） ====================

    /** 学员档案 ID → 学员账号（只含 role=STUDENT；没开通的学员没有条目） */
    public Map<Long, SysUser> accountsByStudentIds(List<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .in(SysUser::getStudentId, studentIds)
                        .eq(SysUser::getRole, RoleConst.STUDENT))
                .stream().collect(Collectors.toMap(SysUser::getStudentId, u -> u, (a, b) -> a));
    }

    /** 已开通学员账号的学员档案 ID（学员列表「账号状态」筛选用） */
    public List<Long> studentIdsWithAccount() {
        return userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getRole, RoleConst.STUDENT)
                        .isNotNull(SysUser::getStudentId))
                .stream().map(SysUser::getStudentId).toList();
    }

    /**
     * 开通学员端账号：账号=学员姓名（重名自动加序号），初始密码 123。
     * 新增学员时随档案同一事务调用；也可对存量学员单独调用（学员列表「开通账号」）。
     */
    public CreatedAccountVO openStudentAccount(LoginUser op, Long studentId) {
        Student s = studentMapper.selectById(studentId);
        if (s == null || s.getIsArchived() == 1) {
            throw BusinessException.bad("学员不存在或已归档");
        }
        SysUser existing = accountOfStudent(studentId);
        if (existing != null) {
            throw BusinessException.bad("该学员已开通账号：" + existing.getUsername());
        }
        String username = freeUsername(s.getName(), null);
        SysUser u = createUser(op, username, s.getName(), RoleConst.STUDENT, null, studentId,
                STUDENT_DEFAULT_PASSWORD);
        CreatedAccountVO vo = new CreatedAccountVO();
        vo.setUserId(u.getId());
        vo.setUsername(u.getUsername());
        vo.setRealName(u.getRealName());
        vo.setRole(RoleConst.STUDENT);
        vo.setInitialPassword(STUDENT_DEFAULT_PASSWORD);
        return vo;
    }

    /**
     * 学员账号随姓名同步（编辑学员档案后调用）：登录名跟随新姓名（同样按重名加序号）；
     * 存量学员尚无账号的，在此补开（v1.2.0 起学员账号不再手工录入）。
     * 必须在学员行的更新之后、同一事务内调用。
     */
    public void syncStudentAccount(LoginUser op, Long studentId) {
        Student s = studentMapper.selectById(studentId);
        if (s == null) {
            return;
        }
        SysUser account = accountOfStudent(studentId);
        if (account == null) {
            openStudentAccount(op, studentId);
            return;
        }
        String oldUsername = account.getUsername();
        String newUsername = oldUsername.equals(s.getName()) ? oldUsername : freeUsername(s.getName(), account.getId());
        SysUser patch = new SysUser();
        patch.setId(account.getId());
        patch.setRealName(s.getName());
        patch.setUsername(newUsername);
        userMapper.updateById(patch);
        if (!Objects.equals(oldUsername, newUsername)) {
            logService.record(op, "USER_UPDATE", s.getName(),
                    "学员账号随姓名变更：" + oldUsername + " → " + newUsername);
        }
    }

    public SysUser accountOfStudent(Long studentId) {
        return userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.STUDENT)
                .eq(SysUser::getStudentId, studentId)
                .last("LIMIT 1"));
    }

    /**
     * v1.2.0 学员账号规则（登录名=姓名、密码 123）切换时，对存量数据做一次性对齐：
     * 新版首次启动时由 InitDataRunner 调用一次，之后不再执行。
     * - 没有账号的学员：补开账号（登录名=姓名，密码 123）；
     * - 已有账号但登录名不是姓名的（旧规则是手机号）：登录名改为姓名（重名加序号），密码统一重置为 123。
     * 已归档学员不处理；账号的启用/停用状态保持不变。登录名已是姓名（或姓名加重名序号）的账号不动
     * （其密码可能已被学员改过）。单个学员处理失败（如姓名无法作为账号）只记日志跳过，不影响启动。
     *
     * @return 补开与改名的账号数
     */
    public int alignStudentAccountsToNameRule() {
        List<Student> students = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                .orderByAsc(Student::getId));
        int aligned = 0;
        for (Student s : students) {
            if (s.getIsArchived() != null && s.getIsArchived() == 1) {
                continue;
            }
            try {
                SysUser account = accountOfStudent(s.getId());
                if (account == null) {
                    openStudentAccount(systemOperator(s), s.getId());
                    aligned++;
                } else if (!isNameAccount(account.getUsername(), s.getName())) {
                    String oldUsername = account.getUsername();
                    String newUsername = freeUsername(s.getName(), account.getId());
                    SysUser patch = new SysUser();
                    patch.setId(account.getId());
                    patch.setRealName(s.getName());
                    patch.setUsername(newUsername);
                    patch.setPassword(BCrypt.hashpw(STUDENT_DEFAULT_PASSWORD, BCrypt.gensalt()));
                    userMapper.updateById(patch);
                    logService.record(systemOperator(s), "USER_UPDATE", s.getName(),
                            "学员账号切换为姓名登录：" + oldUsername + " → " + newUsername + "，密码统一重置为 123");
                    aligned++;
                }
            } catch (BusinessException e) {
                log.warn("学员「{}」的账号未按新规则对齐：{}", s.getName(), e.getMessage());
            }
        }
        return aligned;
    }

    /**
     * 登录名是否已符合「姓名账号」规则：姓名本身，或重名编号（姓名 + 1~2 位序号，如 张伟2）。
     * 旧规则下的手机号账号两者都不是，才需要对齐；重复执行本方法时已对齐的编号账号不会被再次重置密码。
     */
    private static boolean isNameAccount(String username, String name) {
        if (username == null || name == null || name.isBlank()) {
            return false;
        }
        if (username.equals(name)) {
            return true;
        }
        return username.startsWith(name) && username.substring(name.length()).matches("\\d{1,2}");
    }

    /** 系统自动动作的操作人（启动时没有登录态）：归属到学员所在分馆 */
    private LoginUser systemOperator(Student s) {
        LoginUser op = new LoginUser();
        op.setRole(RoleConst.SUPER_ADMIN);
        op.setBranchId(s.getBranchId() == null ? 1L : s.getBranchId());
        op.setRealName("系统");
        return op;
    }

    /**
     * 以姓名生成未被占用的登录账号：姓名本身被占用时依次尝试 姓名2、姓名3 …（最多到 99）。
     * excludeUserId 用于改名场景：账号自己现用的名字不算占用。
     */
    public String freeUsername(String name, Long excludeUserId) {
        String base = name == null ? "" : name.trim();
        if (base.isEmpty()) {
            throw BusinessException.bad("姓名为空，无法生成登录账号");
        }
        // base 最长 48 位：加上两位序号后仍不超过 sys_user.username 的 50 位
        if (base.length() > 48) {
            throw BusinessException.bad("姓名过长，无法作为登录账号（最多 48 个字）");
        }
        for (int i = 1; i <= MAX_NAME_SUFFIX; i++) {
            String candidate = i == 1 ? base : base + i;
            Long cnt = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getUsername, candidate)
                    .ne(excludeUserId != null, SysUser::getId, excludeUserId));
            if (cnt == null || cnt == 0) {
                return candidate;
            }
        }
        throw BusinessException.bad("同名账号过多，无法自动生成登录账号：" + base);
    }

    // ==================== 管理侧账号 ====================

    /** 创建分馆长账号（超管），返回实际生效的初始密码 */
    public String createBranchAdmin(LoginUser op, String username, String realName, String password) {
        createUser(op, username, realName, RoleConst.BRANCH_ADMIN, null, null, password);
        return effectivePassword(password);
    }

    /** 创建教练账号（教练管理模块复用）：password 留空取统一默认值，返回实际生效的初始密码 */
    public String createCoachAccount(LoginUser op, String username, String realName, Long coachId, String password) {
        createUser(op, username, realName, RoleConst.COACH, coachId, null, password);
        return effectivePassword(password);
    }

    /** 未指定密码时取默认初始密码 */
    private static String effectivePassword(String password) {
        return (password == null || password.isBlank()) ? DEFAULT_INITIAL_PASSWORD : password;
    }

    private SysUser createUser(LoginUser op, String username, String realName, String role,
                               Long coachId, Long studentId, String password) {
        assertUsernameFree(username);
        String pwd = effectivePassword(password);
        if (!isPasswordAcceptable(role, pwd)) {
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
        u.setLoginFailCnt(0);
        u.setPassword(BCrypt.hashpw(pwd, BCrypt.gensalt()));
        userMapper.insert(u);
        logService.record(op, "USER_CREATE", realName,
                "创建" + roleName(role) + "账号：" + username);
        return u;
    }

    /**
     * 密码是否可用：除学员账号的统一密码 123 外，一律要求 6–32 位。
     * 学员自行修改密码时仍须 ≥6 位（此时传入的不再是统一密码）。
     */
    public static boolean isPasswordAcceptable(String role, String pwd) {
        if (pwd == null) {
            return false;
        }
        if (RoleConst.STUDENT.equals(role) && STUDENT_DEFAULT_PASSWORD.equals(pwd)) {
            return true;
        }
        return pwd.length() >= 6 && pwd.length() <= 32;
    }

    /** 更新账号：启用/停用、姓名 */
    public void updateAccount(LoginUser op, Long id, Integer status, String realName, String username) {
        SysUser u = userMapper.selectById(id);
        if (u == null) {
            throw BusinessException.bad("账号不存在");
        }
        assertUpdatePermission(op, u);
        SysUser patch = new SysUser();
        patch.setId(id);
        if (status != null) patch.setStatus(status);
        if (realName != null && !realName.isBlank()) patch.setRealName(realName);
        if (username != null && !username.isBlank() && !username.equals(u.getUsername())) {
            if (RoleConst.STUDENT.equals(u.getRole())) {
                throw BusinessException.bad("学员账号的登录名随学员姓名自动维护，不能手工修改");
            }
            assertUsernameFree(username);
            patch.setUsername(username);
        }
        userMapper.updateById(patch);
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
            throw BusinessException.bad("该账号已被使用：" + username);
        }
    }

    /** 权限矩阵：分馆长不可改分馆长/超管账号 */
    private void assertUpdatePermission(LoginUser op, SysUser target) {
        if (RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            return;
        }
        if (RoleConst.BRANCH_ADMIN.equals(target.getRole())
                || RoleConst.SUPER_ADMIN.equals(target.getRole())) {
            throw BusinessException.forbidden("无权操作该账号");
        }
    }

    private String roleName(String role) {
        return switch (role) {
            case RoleConst.SUPER_ADMIN -> "超级管理员";
            case RoleConst.BRANCH_ADMIN -> "分馆长";
            case RoleConst.COACH -> "教练";
            default -> "学员";
        };
    }
}
