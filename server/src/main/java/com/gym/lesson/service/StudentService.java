package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.AlertUtil;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.dto.AdjustDTO;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.dto.StudentUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.LessonAdjustLog;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.LessonAdjustLogMapper;
import com.gym.lesson.mapper.RenewalRecordMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.AdjustLogVO;
import com.gym.lesson.vo.AdjustResultVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.CreatedAccountVO;
import com.gym.lesson.vo.RenewResultVO;
import com.gym.lesson.vo.RenewalVO;
import com.gym.lesson.vo.StudentDetailVO;
import com.gym.lesson.vo.StudentVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 学员管理（PRD FR-03/05/06）：档案 CRUD（删除=归档）、续费事务、课时调整留痕、数据范围隔离。
 *
 * v1.2.0 起：
 * - 不限次卡（半年卡）：档案 unlimited=1，课时余额恒为 0，签到只记出勤；续费只延长有效期；不可课时调整；
 * - 新增学员：分馆长/超管可指定所属教练；教练也可新增，所属教练固定为本人；编辑/删除仍仅管理侧；
 * - 学员账号：不再手工录入登录手机号，新增学员时自动开通（账号=姓名、初始密码 123，PRD 3.3 规则 1）。
 */
@Service
@RequiredArgsConstructor
public class StudentService {

    private final StudentMapper studentMapper;
    private final RenewalRecordMapper renewalMapper;
    private final LessonAdjustLogMapper adjustMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final CoachMapper coachMapper;
    private final DictService dictService;
    private final ConfigService configService;
    private final OperationLogService logService;
    private final SysUserService userService;

    // ==================== 查询 ====================

    /** 分页查询：管理侧全量；教练强制限定所带学员（PRD 3.2 数据范围规则） */
    public PageResult<StudentVO> page(StudentQueryDTO q, LoginUser op) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员请使用学员端查看本人信息");
        }
        LambdaQueryWrapper<Student> w = baseWrapper(q);
        if (RoleConst.COACH.equals(op.getRole())) {
            w.eq(Student::getCoachId, requireCoachProfile(op));
        }
        Page<Student> page = studentMapper.selectPage(Page.of(q.safePageNum(), q.safePageSize()), w);
        return PageResult.of(page.getTotal(), toVOs(page.getRecords()));
    }

    /** 导出/列表用：不分页（导出当前筛选结果） */
    public List<Student> listForExport(StudentQueryDTO q, LoginUser op) {
        LambdaQueryWrapper<Student> w = baseWrapper(q);
        if (RoleConst.COACH.equals(op.getRole())) {
            w.eq(Student::getCoachId, requireCoachProfile(op));
        }
        return studentMapper.selectList(w);
    }

    /**
     * 通用查询条件。预警过滤（alertOnly）用 SQL 表达：
     * 触发任一档 = （非不限次 且 课时 ≤ 阈值）或 到期日早于等于「今天 + 临到期天数」。
     * 截止日期在 Java 侧计算，保证可移植（MySQL/H2 一致）。
     */
    private LambdaQueryWrapper<Student> baseWrapper(StudentQueryDTO q) {
        LambdaQueryWrapper<Student> w = new LambdaQueryWrapper<Student>()
                .eq(Student::getIsArchived, 0);
        if (q.getProject() != null && !q.getProject().isBlank() && !"全部".equals(q.getProject())) {
            w.eq(Student::getProject, q.getProject());
        }
        if (q.getKeyword() != null && !q.getKeyword().isBlank()) {
            String kw = "%" + q.getKeyword().trim() + "%";
            w.and(x -> x.like(Student::getName, kw).or().like(Student::getParentPhone, kw));
        }
        if (Boolean.TRUE.equals(q.getAlertOnly())) {
            LocalDate nearExpireDeadline = LocalDate.now().plusDays(configService.nearExpireDays());
            int threshold = configService.lowLessonThreshold();
            w.and(x -> x.and(y -> y.eq(Student::getUnlimited, 0).le(Student::getLessonCount, threshold))
                    .or().le(Student::getExpireDate, nearExpireDeadline));
        }
        if (q.getAccountStatus() != null) {
            // 开通与否以 sys_user 的学员账号为准；两步查询而不是拼子查询，避免手写 SQL 片段
            List<Long> opened = userService.studentIdsWithAccount();
            if (q.getAccountStatus() == 1) {
                w.in(!opened.isEmpty(), Student::getId, opened);
                w.apply(opened.isEmpty(), "1 = 0");
            } else if (!opened.isEmpty()) {
                w.notIn(Student::getId, opened);
            }
        }
        // 排序沿用单机版：到期时间升序 + 姓名升序
        w.orderByAsc(Student::getExpireDate).orderByAsc(Student::getName);
        return w;
    }

    public List<StudentVO> toVOs(List<Student> students) {
        if (students.isEmpty()) {
            return List.of();
        }
        int lowThreshold = configService.lowLessonThreshold();
        int nearExpireDays = configService.nearExpireDays();
        Map<Long, String> coachNames = coachNames(students);
        Map<Long, SysUser> accounts = userService.accountsByStudentIds(
                students.stream().map(Student::getId).toList());
        return students.stream()
                .map(s -> {
                    StudentVO v = StudentVO.from(s,
                            s.getCoachId() == null ? null : coachNames.get(s.getCoachId()),
                            lowThreshold, nearExpireDays);
                    SysUser account = accounts.get(s.getId());
                    if (account != null) {
                        v.setAccountName(account.getUsername());
                        v.setAccountStatus(account.getStatus() == null || account.getStatus() == 1 ? 1 : 0);
                    }
                    return v;
                })
                .toList();
    }

    private Map<Long, String> coachNames(List<Student> students) {
        List<Long> ids = students.stream()
                .map(Student::getCoachId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        return coachMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Coach::getId, Coach::getName, (a, b) -> a));
    }

    /** 学员详情（含数据范围校验）：档案 + 续费历史 + 最近消课 + 调整留痕 */
    public StudentDetailVO detail(Long id, LoginUser op) {
        Student s = scopeChecked(id, op);
        int low = configService.lowLessonThreshold();
        int near = configService.nearExpireDays();
        StudentDetailVO d = new StudentDetailVO();
        d.setStudent(toVOs(List.of(s)).get(0));

        List<RenewalRecord> renewals = renewalMapper.selectList(
                new LambdaQueryWrapper<RenewalRecord>()
                        .eq(RenewalRecord::getStudentId, id)
                        .orderByDesc(RenewalRecord::getRenewTime));
        d.setRenewals(renewals.stream().map(RenewalVO::from).toList());
        // 累计小结（沿用单机版详情页）
        d.setRenewalCount(renewals.size());
        d.setRenewalTotalPrice(renewals.stream()
                .map(r -> r.getPrice() == null ? BigDecimal.ZERO : r.getPrice())
                .reduce(BigDecimal.ZERO, BigDecimal::add).toPlainString());
        d.setRenewalTotalLessons(renewals.stream()
                .mapToInt(r -> r.getLessonCount() == null ? 0 : r.getLessonCount()).sum());

        RecordQueryDTO rq = new RecordQueryDTO();
        rq.setStudentId(id);
        rq.setPageSize(20);
        com.baomidou.mybatisplus.core.metadata.IPage<ConsumptionVO> page = consumptionMapper.pageQuery(Page.of(1, 20), rq);
        StudentDetailVO.PageRecords pr = new StudentDetailVO.PageRecords();
        pr.setTotal(page.getTotal());
        pr.setList(page.getRecords());
        d.setRecentRecords(pr);

        List<LessonAdjustLog> logs = adjustMapper.selectList(
                new LambdaQueryWrapper<LessonAdjustLog>()
                        .eq(LessonAdjustLog::getStudentId, id)
                        .orderByDesc(LessonAdjustLog::getId));
        d.setAdjustLogs(logs.stream().map(AdjustLogVO::from).toList());
        return d;
    }

    /** 取学员（存在 + 未归档），异常信息不泄露资源存在性 */
    public Student mustExist(Long id) {
        Student s = studentMapper.selectById(id);
        if (s == null || s.getIsArchived() == 1) {
            throw BusinessException.forbidden("学员不存在或已归档");
        }
        return s;
    }

    /**
     * 数据范围校验（PRD 3.2 / 6.5.3）：
     * 教练仅所带学员；学员仅本人；管理侧放行。不通过抛 403。
     */
    public Student scopeChecked(Long id, LoginUser op) {
        Student s = mustExist(id);
        switch (op.getRole()) {
            case RoleConst.COACH -> {
                if (!Objects.equals(op.getCoachId(), s.getCoachId())) {
                    throw BusinessException.forbidden("该学员不由您负责，无法查看");
                }
            }
            case RoleConst.STUDENT -> {
                if (!Objects.equals(op.getStudentId(), s.getId())) {
                    throw BusinessException.forbidden("仅可查看本人信息");
                }
            }
            default -> { }
        }
        return s;
    }

    /**
     * 教练的教练档案 ID。未关联教练档案的教练账号没有「所带学员」可言：这里直接拒绝，
     * 不能返回 null——null 会让查询里的归属条件被跳过（XML 的 <if test="... != null">），等于放行全馆数据。
     */
    public Long requireCoachProfile(LoginUser op) {
        if (op.getCoachId() == null) {
            throw BusinessException.forbidden("当前账号未关联教练档案，请联系分馆长");
        }
        return op.getCoachId();
    }

    // ==================== 档案维护 ====================

    /**
     * 新增学员（分馆长/超管/教练）：档案落库后同一事务内自动开通学员端账号（账号=姓名，初始密码 123）。
     * 教练新增时所属教练固定为本人，入参里的 coachId 不生效。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long create(LoginUser op, StudentUpsertDTO dto) {
        boolean coachCreating = RoleConst.COACH.equals(op.getRole());
        if (!coachCreating && !RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管/教练可新增学员");
        }
        Long coachId = coachCreating ? requireCoachProfile(op) : dto.getCoachId();

        Student s = new Student();
        assertUpsert(op, dto, null, coachId);
        applyUpsert(s, dto, coachId);
        s.setBranchId(1L);
        s.setIsArchived(0);
        studentMapper.insert(s);
        logService.record(op, "STUDENT_CREATE", s.getName(), "新增学员：" + s.getName());

        // 账号开不出来（如姓名过长）时整条回滚，避免留下没有账号的学员
        userService.openStudentAccount(op, s.getId());
        return s.getId();
    }

    /** 编辑学员档案（仅管理侧）：改名后学员账号的登录名随之同步；存量无账号学员在此补开 */
    @Transactional(rollbackFor = Exception.class)
    public void update(LoginUser op, Long id, StudentUpsertDTO dto) {
        Student before = scopeChecked(id, op);
        assertUpsert(op, dto, id, dto.getCoachId());
        Student patch = new Student();
        patch.setId(id);
        applyUpsert(patch, dto, dto.getCoachId());
        studentMapper.updateById(patch);
        logService.record(op, "STUDENT_UPDATE", before.getName(), "编辑学员档案：" + before.getName());
        userService.syncStudentAccount(op, id);
    }

    /**
     * 表单校验（Controller 的 Bean Validation 之外的服务端兜底，单测直接调服务层也走这里）。
     * coachId 为最终生效的所属教练：教练本人新增时是登录态里的教练档案 ID，而不是入参。
     */
    private void assertUpsert(LoginUser op, StudentUpsertDTO dto, Long editingId, Long coachId) {
        // 基础档案编辑仅管理侧（PRD 权限矩阵：教练只能新增，不能改档案）
        if (editingId != null && !RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可编辑学员档案");
        }
        if (dto.getName() == null || dto.getName().isBlank()) {
            throw BusinessException.bad("姓名不能为空");
        }
        if (dto.getParentPhone() == null || dto.getParentPhone().isBlank()) {
            throw BusinessException.bad("家长联系方式不能为空");
        }
        if (dto.getProject() == null || dto.getProject().isBlank()) {
            throw BusinessException.bad("学习项目不能为空");
        }
        if (dto.getLessonType() == null || dto.getLessonType().isBlank()) {
            throw BusinessException.bad("课时类型不能为空");
        }
        if (dto.getExpireDate() == null) {
            throw BusinessException.bad("到期时间不能为空");
        }
        if (dto.getRegistrationPrice() == null) {
            throw BusinessException.bad("报名价格不能为空");
        }
        // 所属教练必填（v1.2.0），且须是在职教练
        if (coachId == null) {
            throw BusinessException.bad("所属教练不能为空");
        }
        Coach coach = coachMapper.selectById(coachId);
        if (coach == null || coach.getStatus() == null || coach.getStatus() != 1) {
            throw BusinessException.bad("所属教练不存在或已停用");
        }
        dictService.assertValid(com.gym.lesson.entity.DictItem.TYPE_PROJECT, dto.getProject());
        dictService.assertValid(com.gym.lesson.entity.DictItem.TYPE_LESSON_TYPE, dto.getLessonType());
        // 普通课时卡必须填课时数量；不限次卡没有课时余额，忽略该字段
        if (!dto.hasUnlimitedCard() && dto.getLessonCount() == null) {
            throw BusinessException.bad("课时数量不能为空");
        }
    }

    private void applyUpsert(Student s, StudentUpsertDTO dto, Long coachId) {
        s.setName(dto.getName().trim());
        s.setBirthDate(dto.getBirthDate());
        s.setParentPhone(dto.getParentPhone().trim());
        s.setProject(dto.getProject());
        // 不限次卡不维护课时余额，统一置 0，避免从普通卡切换后残留数字
        s.setUnlimited(dto.hasUnlimitedCard() ? 1 : 0);
        s.setLessonCount(dto.hasUnlimitedCard() ? 0 : dto.getLessonCount());
        s.setExpireDate(dto.getExpireDate());
        s.setLessonType(dto.getLessonType());
        s.setRegistrationPrice(dto.getRegistrationPrice());
        s.setCoachId(coachId);
        s.setRemark(dto.getRemark());
    }

    /** 删除 = 归档（逻辑删除）：历史消课/续费/调整留痕全部保留可追溯（PRD 4.3） */
    public void archive(LoginUser op, Long id) {
        Student s = mustExist(id);
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可删除学员");
        }
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, id)
                .set(Student::getIsArchived, 1));
        logService.record(op, "STUDENT_ARCHIVE", s.getName(),
                "归档学员（历史记录保留）：" + s.getName());
    }

    // ==================== 续费（FR-05，事务） ====================

    /**
     * 续费 = 加课时（可延长到期日）+ 续费历史留痕，同一事务原子完成（继承单机版语义）。
     * v1.3.0：续费时无论原先是什么卡类型，均可重新选择限次（课时卡）或不限次（半年卡）：
     * - 选限次：课时数必填（≥1），原为不限次时从 0 起算，原为限次时累加；
     * - 选不限次：新到期时间必填，课时余额置 0（不限次卡不维护课时数）。
     */
    @Transactional(rollbackFor = Exception.class)
    public RenewResultVO renew(LoginUser op, Long id, RenewDTO dto) {
        Student s = scopeChecked(id, op);
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可办理续费");
        }
        if (dto.getPrice() == null) {
            throw BusinessException.bad("请输入续费价格");
        }
        // 行锁读取，保证并发续费/消课下余额精确
        Student locked = studentMapper.selectByIdForUpdate(id);
        boolean prevUnlimited = locked.hasUnlimitedCard();
        boolean targetUnlimited = dto.getUnlimited() != null ? dto.getUnlimited() : prevUnlimited;
        if (!targetUnlimited && (dto.getLessonCount() == null || dto.getLessonCount() < 1)) {
            throw BusinessException.bad("续费课时数至少为 1");
        }
        if (targetUnlimited && dto.getExpireDate() == null) {
            throw BusinessException.bad("不限次学员续费请填写新到期时间");
        }
        int added = targetUnlimited ? 0 : dto.getLessonCount();
        int before = prevUnlimited ? 0 : (locked.getLessonCount() == null ? 0 : locked.getLessonCount());
        int after = targetUnlimited ? 0 : before + added;

        Student patch = new Student();
        patch.setId(id);
        patch.setUnlimited(targetUnlimited ? 1 : 0);
        patch.setLessonCount(after);
        if (dto.getExpireDate() != null) {
            patch.setExpireDate(dto.getExpireDate());
        }
        studentMapper.updateById(patch);

        RenewalRecord r = new RenewalRecord();
        r.setStudentId(id);
        r.setPrice(dto.getPrice());
        r.setLessonCount(added);
        r.setUnlimited(targetUnlimited ? 1 : 0);
        r.setExpireDate(dto.getExpireDate());
        r.setRemark(dto.getRemark());
        r.setOperatorId(op.getId());
        renewalMapper.insert(r);

        String switchNote = "";
        if (prevUnlimited != targetUnlimited) {
            switchNote = targetUnlimited ? "（由限次转为不限次）" : "（由不限次转为限次）";
        }
        logService.record(op, "RENEW", s.getName(), targetUnlimited
                ? "续费 ¥" + dto.getPrice() + "，不限次卡有效期至 " + dto.getExpireDate() + switchNote
                : "续费 ¥" + dto.getPrice() + "，+" + added + " 课时（" + before + "→" + after + "）" + switchNote);

        RenewResultVO vo = new RenewResultVO();
        vo.setStudentId(id);
        vo.setName(s.getName());
        vo.setUnlimited(targetUnlimited);
        vo.setBefore(before);
        vo.setAfter(after);
        vo.setPrice(dto.getPrice());
        vo.setLessonCount(added);
        vo.setExpireDate((dto.getExpireDate() == null ? locked.getExpireDate() : dto.getExpireDate()).toString());
        return vo;
    }

    public List<RenewalVO> renewals(Long id, LoginUser op) {
        scopeChecked(id, op);
        return renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>()
                        .eq(RenewalRecord::getStudentId, id)
                        .orderByDesc(RenewalRecord::getRenewTime))
                .stream().map(RenewalVO::from).toList();
    }

    // ==================== 课时调整（FR-06，留痕） ====================

    /**
     * 课时调整：原因必填、结果非负、全程留痕。
     * 教练仅可调整所带学员且单次 +1 以内（超权限由分馆长操作，PRD 4.6 规则 4）。
     * 不限次学员没有课时余额，不做课时调整。
     */
    @Transactional(rollbackFor = Exception.class)
    public AdjustResultVO adjust(LoginUser op, Long id, AdjustDTO dto) {
        if (dto.getDelta() == null || dto.getDelta() == 0) {
            throw BusinessException.bad("调整量不能为 0");
        }
        // 原因必填的服务端兜底校验（Controller @NotBlank 之外的第二道防线）
        if (dto.getReason() == null || dto.getReason().isBlank()) {
            throw BusinessException.bad("调整原因不能为空");
        }
        Student s = scopeChecked(id, op);
        if (s.hasUnlimitedCard()) {
            throw BusinessException.bad("不限次学员没有课时余额，无需调整");
        }
        if (RoleConst.COACH.equals(op.getRole()) && dto.getDelta() > 1) {
            throw BusinessException.forbidden("教练单次调整上限 +1 课时，更大调整请联系馆长");
        }
        Student locked = studentMapper.selectByIdForUpdate(id);
        int before = locked.getLessonCount();
        int after = before + dto.getDelta();
        if (after < 0) {
            throw BusinessException.bad("调整后课时不能为负数（当前剩余 " + before + "）");
        }
        Student patch = new Student();
        patch.setId(id);
        patch.setLessonCount(after);
        studentMapper.updateById(patch);

        LessonAdjustLog log = new LessonAdjustLog();
        log.setStudentId(id);
        log.setDelta(dto.getDelta());
        log.setBeforeCount(before);
        log.setAfterCount(after);
        log.setReason(dto.getReason().trim());
        log.setOperatorId(op.getId());
        adjustMapper.insert(log);

        logService.record(op, "ADJUST", s.getName(),
                "课时调整 " + (dto.getDelta() > 0 ? "+" : "") + dto.getDelta()
                        + "（" + before + "→" + after + "），原因：" + dto.getReason());

        AdjustResultVO vo = new AdjustResultVO();
        vo.setStudentId(id);
        vo.setName(s.getName());
        vo.setBefore(before);
        vo.setAfter(after);
        vo.setDelta(dto.getDelta());
        return vo;
    }

    public List<AdjustLogVO> adjustLogs(Long id, LoginUser op) {
        scopeChecked(id, op);
        return adjustMapper.selectList(new LambdaQueryWrapper<LessonAdjustLog>()
                        .eq(LessonAdjustLog::getStudentId, id)
                        .orderByDesc(LessonAdjustLog::getId))
                .stream().map(AdjustLogVO::from).toList();
    }

    // ==================== 教练指派（FR-04） ====================

    public void assignCoach(LoginUser op, List<Long> studentIds, Long coachId) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可指派学员");
        }
        Coach c = coachMapper.selectById(coachId);
        if (c == null || c.getStatus() != 1) {
            throw BusinessException.bad("教练不存在或已停用");
        }
        List<Student> targets = studentIds == null || studentIds.isEmpty()
                ? List.of() : studentMapper.selectBatchIds(studentIds);
        List<String> names = new ArrayList<>();
        for (Student s : targets) {
            if (s.getIsArchived() == 1) continue;
            studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                    .eq(Student::getId, s.getId())
                    .set(Student::getCoachId, coachId));
            names.add(s.getName());
        }
        logService.record(op, "ASSIGN_COACH", c.getName(),
                "指派教练 " + c.getName() + "：" + String.join("、", names));
    }

    // ==================== 学员账号开通（FR-03/13） ====================

    /** 为存量学员开通学员端账号（账号=姓名，初始密码 123）；新增学员时已自动开通，无需再调 */
    public CreatedAccountVO openAccount(LoginUser op, Long id) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可开通学员账号");
        }
        return userService.openStudentAccount(op, id);
    }

    /** 供导出取账号状态用：一批学员里有账号的 → 账号名 */
    public Map<Long, String> accountNames(List<Student> students) {
        Map<Long, SysUser> accounts = userService.accountsByStudentIds(
                students.stream().map(Student::getId).toList());
        Map<Long, String> names = new HashMap<>();
        accounts.forEach((studentId, u) -> names.put(studentId, u.getUsername()));
        return names;
    }
}
