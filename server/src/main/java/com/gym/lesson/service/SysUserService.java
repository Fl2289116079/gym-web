package com.gym.lesson.service;

import cn.dev33.satoken.secure.BCrypt;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.AccountDeleteResultVO;
import com.gym.lesson.vo.AccountVO;
import com.gym.lesson.vo.CreatedAccountVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final CoachMapper coachMapper;
    private final com.gym.lesson.mapper.GymBranchMapper branchMapper;
    private final ScheduleService scheduleService;
    private final StudentCoachService studentCoachService;

    public PageResult<AccountVO> listAccounts(LoginUser op, String role, String keyword,
                                              long pageNum, long pageSize) {
        // 分馆长只看本馆的教练/学员账号（数据层已按本馆过滤）；超管看全部分馆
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
        // 已删除的账号不再出现在列表里（行保留，历史记录仍能取到姓名）
        w.eq(SysUser::getIsDeleted, 0);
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

    /** 学员档案 ID → 学员账号（只含 role=STUDENT，且未删除；没开通或账号已被删除的学员没有条目） */
    public Map<Long, SysUser> accountsByStudentIds(List<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .in(SysUser::getStudentId, studentIds)
                        .eq(SysUser::getRole, RoleConst.STUDENT)
                        .eq(SysUser::getIsDeleted, 0))
                .stream().collect(Collectors.toMap(SysUser::getStudentId, u -> u, (a, b) -> a));
    }

    /** 已开通学员账号的学员档案 ID（学员列表「账号状态」筛选用） */
    public List<Long> studentIdsWithAccount() {
        return userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getRole, RoleConst.STUDENT)
                        .eq(SysUser::getIsDeleted, 0)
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
        // 学员账号跟着学员档案的分馆走：超管跨馆建学员时，账号不能落到超管自己的分馆
        SysUser u = createUser(op, username, s.getName(), RoleConst.STUDENT,
                s.getBranchId() == null ? BranchScope.of(op) : s.getBranchId(), null, studentId,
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
            // 账号被超管删除过的，不在编辑档案时自动补开（删除即收回登录；确需恢复的在学员列表里手动「开通」）
            if (hasDeletedAccount(studentId)) {
                return;
            }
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
                .eq(SysUser::getIsDeleted, 0)
                .eq(SysUser::getStudentId, studentId)
                .last("LIMIT 1"));
    }

    /** 该学员的账号是否被超管删除过（v1.4.0）：删除过的不再随档案编辑自动补开 */
    public boolean hasDeletedAccount(Long studentId) {
        return userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.STUDENT)
                .eq(SysUser::getStudentId, studentId)
                .eq(SysUser::getIsDeleted, 1)) > 0;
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
            // 占用判断是全库口径（见 SysUserMapper#countUsername）；已删除账号的登录名已在删除时改写，这里再排除一次只是双保险
            if (userMapper.countUsername(candidate, excludeUserId) == 0) {
                return candidate;
            }
        }
        throw BusinessException.bad("同名账号过多，无法自动生成登录账号：" + base);
    }

    // ==================== 管理侧账号 ====================

    /**
     * 创建分馆长账号（超管），返回实际生效的初始密码。
     * branchId 是这个分馆长管理的分馆：不传时取超管自己的分馆（第一个分馆）。
     */
    public String createBranchAdmin(LoginUser op, String username, String realName, String password, Long branchId) {
        if (branchId != null && branchMapper.selectById(branchId) == null) {
            throw BusinessException.bad("所属分馆不存在");
        }
        SysUser u = createUser(op, username, realName, RoleConst.BRANCH_ADMIN, branchId, null, null, password);
        // v1.7.1 分馆长默认兼任教练（PRD 3.3 规则 8）：创建账号即自动建档绑定，可被选为教练
        bindBranchAdminCoachProfile(u);
        return effectivePassword(password);
    }

    /**
     * 分馆长兼任教练（v1.7.1，PRD 3.3 规则 8）：给分馆长账号绑定教练档案；还没有档案时按账号的
     * 姓名/手机号/分馆自动建一条。幂等：已绑定或非分馆长账号直接跳过；同手机号的档案复用不重建。
     * 存量账号由 InitDataRunner 在启动时逐个补齐，超管新建分馆长走 createBranchAdmin。
     */
    public void bindBranchAdminCoachProfile(SysUser u) {
        if (u == null || u.getId() == null
                || !RoleConst.BRANCH_ADMIN.equals(u.getRole())
                || u.getCoachId() != null) {
            return;
        }
        Coach existing = coachMapper.selectOne(new LambdaQueryWrapper<Coach>()
                .eq(Coach::getPhone, u.getUsername())
                .eq(Coach::getBranchId, u.getBranchId())
                .eq(Coach::getIsDeleted, 0)
                .last("LIMIT 1"));
        Long coachId;
        if (existing != null) {
            coachId = existing.getId();
        } else {
            Coach c = new Coach();
            c.setBranchId(u.getBranchId());
            c.setName(u.getRealName());
            c.setPhone(u.getUsername());
            c.setStatus(1);
            c.setIsDeleted(0);
            c.setRemark("分馆长兼任教练（系统自动创建）");
            coachMapper.insert(c);
            coachId = c.getId();
        }
        SysUser patch = new SysUser();
        patch.setId(u.getId());
        patch.setCoachId(coachId);
        userMapper.updateById(patch);
        log.info("分馆长 {} 已绑定教练档案 coachId={}", u.getUsername(), coachId);
    }

    /** 创建教练账号（教练管理模块复用）：password 留空取统一默认值，返回实际生效的初始密码 */
    public String createCoachAccount(LoginUser op, String username, String realName, Long coachId, Long branchId,
                                     String password) {
        createUser(op, username, realName, RoleConst.COACH, branchId, coachId, null, password);
        return effectivePassword(password);
    }

    /** 未指定密码时取默认初始密码 */
    private static String effectivePassword(String password) {
        return (password == null || password.isBlank()) ? DEFAULT_INITIAL_PASSWORD : password;
    }

    /**
     * @param branchId 账号所属分馆。学员、教练账号跟档案走（由调用方传档案的分馆）；
     *                 分馆长账号由超管指定。不传时取操作人的分馆（请求里已带分馆范围时就用那个分馆）
     */
    private SysUser createUser(LoginUser op, String username, String realName, String role,
                               Long branchId, Long coachId, Long studentId, String password) {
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
        u.setBranchId(branchId == null ? BranchScope.of(op) : branchId);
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
        if (u == null || isDeleted(u)) {
            throw BusinessException.bad("账号不存在或已被删除");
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
        // v1.7.1：兼任教练的分馆长改名/改手机号后，绑定的教练档案同步更新（教练下拉、学员端展示用的都是档案信息）
        if (RoleConst.BRANCH_ADMIN.equals(u.getRole()) && u.getCoachId() != null) {
            Coach coachPatch = new Coach();
            coachPatch.setId(u.getCoachId());
            if (patch.getRealName() != null) {
                coachPatch.setName(patch.getRealName());
            }
            if (patch.getUsername() != null) {
                coachPatch.setPhone(patch.getUsername());
            }
            if (coachPatch.getName() != null || coachPatch.getPhone() != null) {
                coachMapper.updateById(coachPatch);
            }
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
                .eq(SysUser::getUsername, username)
                .eq(SysUser::getIsDeleted, 0));
    }

    public void assertUsernameFree(String username) {
        if (userMapper.countUsername(username, null) > 0) {
            throw BusinessException.bad("该账号已被使用：" + username);
        }
    }

    // ==================== 删除账号（v1.4.0，仅超管） ====================

    /**
     * 二次校验当前超管的登录密码（删除账号这类不可恢复的操作用）。
     * 与数据回档一致：密码错误直接提示，不累计登录失败次数（操作人已登录，不是在猜密码）。
     */
    public void assertSuperPassword(LoginUser op, String password) {
        if (password == null || password.isBlank()) {
            throw BusinessException.bad("请输入登录密码以确认删除");
        }
        SysUser me = op == null ? null : userMapper.selectById(op.getId());
        // checkpw 遇到非 BCrypt 格式的串会抛异常，先判格式
        boolean ok = me != null
                && RoleConst.SUPER_ADMIN.equals(me.getRole())
                && me.getPassword() != null
                && me.getPassword().startsWith("$2")
                && BCrypt.checkpw(password, me.getPassword());
        if (!ok) {
            throw BusinessException.bad("登录密码不正确，已取消删除");
        }
    }

    /**
     * 删除账号（PRD 4.12，v1.4.0）：仅超管，须校验超管登录密码；「停用」功能保留不变。
     *
     * 不做物理删除：账号打 is_deleted 标记并停用、登录名改写以腾出给后续新建、在线会话立即失效；
     * 历史消课/续费/积分记录靠 operator_id 关联取姓名，物理删除会让这些记录的经办人变成空白。
     * - 教练账号：教练档案一并标记删除，名下学员全部释放（没有其他教练的学员即「未设置所属教练」，
     *   各端列表标蓝色），名下的排课班级一并删除，已上的课次与消课记录保留；
     * - 学员账号：只收回登录，学员档案保留（档案本身的删除仍是学员管理里的「归档」）；
     * - 分馆长账号：只删账号。
     * 超级管理员账号不可删除（防止把系统锁死）。
     */
    @Transactional(rollbackFor = Exception.class)
    public AccountDeleteResultVO deleteAccount(LoginUser op, Long userId, String password) {
        if (op == null || !RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            throw BusinessException.forbidden("仅超级管理员可删除账号");
        }
        assertSuperPassword(op, password);
        SysUser target = userMapper.selectById(userId);
        if (target == null || isDeleted(target)) {
            throw BusinessException.bad("账号不存在或已被删除");
        }
        if (RoleConst.SUPER_ADMIN.equals(target.getRole())) {
            throw BusinessException.bad("超级管理员账号不能删除");
        }

        AccountDeleteResultVO vo = new AccountDeleteResultVO();
        vo.setUserId(userId);
        vo.setUsername(target.getUsername());
        vo.setRealName(target.getRealName());
        vo.setRole(target.getRole());
        // 教练账号，或兼任教练的分馆长账号（v1.7.1）：随账号删除教练档案（释放学员、取消排课）
        boolean hasCoachProfile = target.getCoachId() != null
                && (RoleConst.COACH.equals(target.getRole()) || RoleConst.BRANCH_ADMIN.equals(target.getRole()));
        if (hasCoachProfile) {
            removeCoachProfile(target.getCoachId(), vo);
        }

        SysUser patch = new SysUser();
        patch.setId(userId);
        patch.setIsDeleted(1);
        patch.setStatus(0);
        patch.setUsername(tombstoneUsername(target));
        userMapper.updateById(patch);
        // 在线会话立即失效（Auth.current 的回源分支也会拦截已删除账号，这里是双保险）
        try {
            StpUtil.logout(userId);
        } catch (Exception e) {
            log.warn("删除账号 {} 时清理在线会话失败：{}", userId, e.getMessage());
        }

        String detail = "删除" + roleName(target.getRole()) + "账号：" + target.getUsername();
        if (hasCoachProfile) {
            detail += "，释放学员 " + vo.getReleasedStudents() + " 名（其中 " + vo.getNoCoachStudents()
                    + " 名未设置所属教练），取消排课 " + vo.getCancelledSchedules() + " 节";
        }
        logService.record(op, "USER_DELETE", target.getRealName(), detail);
        return vo;
    }

    /**
     * 教练档案随账号删除：释放名下全部学员、删除名下的排课班级、档案标记删除。
     * 单独暴露给「只有教练档案、没有账号」的历史数据（CoachService#delete），正常删除走 deleteAccount。
     */
    public AccountDeleteResultVO removeCoachProfile(Long coachId, AccountDeleteResultVO vo) {
        Coach coach = coachMapper.selectById(coachId);
        if (coach == null || (coach.getIsDeleted() != null && coach.getIsDeleted() == 1)) {
            return vo;
        }
        List<Long> released = studentCoachService.releaseAllStudents(coachId);
        vo.setReleasedStudents(released.size());
        if (!released.isEmpty()) {
            vo.setNoCoachStudents(studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                    .in(Student::getId, released)
                    .isNull(Student::getCoachId)).intValue());
        }
        // 这个教练的班级没人上了，连同班里的学员、约课一并删除；已上的课次与消课记录保留
        vo.setCancelledSchedules(scheduleService.deleteByCoach(coachId));
        // v1.7.1：档案可能是分馆长兼任的——把引用它的账号全部解绑，避免留下悬空的教练身份
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getCoachId, coachId)
                .set(SysUser::getCoachId, null));
        Coach patch = new Coach();
        patch.setId(coachId);
        patch.setIsDeleted(1);
        patch.setStatus(0);
        coachMapper.updateById(patch);
        return vo;
    }

    public AccountDeleteResultVO removeCoachProfile(Long coachId) {
        return removeCoachProfile(coachId, new AccountDeleteResultVO());
    }

    /**
     * 已删除账号的登录名改写：把原登录名（手机号 / 姓名）腾出来给后续新建的账号，
     * 又不撞 sys_user.username 的唯一索引。改写后的行不会出现在任何列表里，只在数据库里留痕。
     */
    private static String tombstoneUsername(SysUser u) {
        String suffix = "#deleted#" + u.getId();
        String base = u.getUsername() == null || u.getUsername().isBlank() ? "user" : u.getUsername();
        if (base.length() + suffix.length() > 50) {
            base = base.substring(0, 50 - suffix.length());
        }
        return base + suffix;
    }

    private static boolean isDeleted(SysUser u) {
        return u.getIsDeleted() != null && u.getIsDeleted() == 1;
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
