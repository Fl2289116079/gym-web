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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 学员管理（PRD FR-03/05/06）：档案 CRUD（删除=归档）、续费事务、课时调整留痕、数据范围隔离。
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
            w.eq(Student::getCoachId, op.getCoachId());
        }
        Page<Student> page = studentMapper.selectPage(Page.of(q.safePageNum(), q.safePageSize()), w);
        List<StudentVO> list = toVOs(page.getRecords());
        return PageResult.of(page.getTotal(), list);
    }

    /** 导出/列表用：不分页（导出当前筛选结果） */
    public List<Student> listForExport(StudentQueryDTO q, LoginUser op) {
        LambdaQueryWrapper<Student> w = baseWrapper(q);
        if (RoleConst.COACH.equals(op.getRole())) {
            w.eq(Student::getCoachId, op.getCoachId());
        }
        return studentMapper.selectList(w);
    }

    /**
     * 通用查询条件。预警过滤（alertOnly）用 SQL 表达：
     * 触发任一档 = 课时 ≤ 阈值 或 到期日早于等于「今天 + 临到期天数」。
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
            w.and(x -> x.le(Student::getLessonCount, threshold)
                    .or().le(Student::getExpireDate, nearExpireDeadline));
        }
        if (q.getAccountStatus() != null) {
            if (q.getAccountStatus() == 1) {
                w.isNotNull(Student::getAccountPhone).ne(Student::getAccountPhone, "");
            } else {
                w.and(x -> x.isNull(Student::getAccountPhone).or().eq(Student::getAccountPhone, ""));
            }
        }
        // 排序沿用单机版：到期时间升序 + 姓名升序
        w.orderByAsc(Student::getExpireDate).orderByAsc(Student::getName);
        return w;
    }

    public List<StudentVO> toVOs(List<Student> students) {
        int lowThreshold = configService.lowLessonThreshold();
        int nearExpireDays = configService.nearExpireDays();
        Map<Long, String> coachNames = coachNames(students);
        Map<Long, Integer> accountStatus = userService.accountStatusByStudentIds(
                students.stream().map(Student::getId).toList());
        return students.stream()
                .map(s -> StudentVO.from(s,
                        s.getCoachId() == null ? null : coachNames.get(s.getCoachId()),
                        lowThreshold, nearExpireDays))
                .peek(v -> {
                    // 已开通账号（accountStatus!=null）时用真实账号状态覆盖（默认启用）
                    if (v.getAccountStatus() != null && v.getId() != null) {
                        v.setAccountStatus(accountStatus.getOrDefault(v.getId(), 1));
                    }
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
        d.setStudent(StudentVO.from(s, coachName(s), low, near));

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

    private String coachName(Student s) {
        if (s.getCoachId() == null) return null;
        Coach c = coachMapper.selectById(s.getCoachId());
        return c == null ? null : c.getName();
    }

    // ==================== 档案维护 ====================

    public Long create(LoginUser op, StudentUpsertDTO dto) {
        assertUpsert(op, dto, null);
        Student s = new Student();
        applyUpsert(s, dto);
        s.setBranchId(1L);
        s.setIsArchived(0);
        studentMapper.insert(s);
        logService.record(op, "STUDENT_CREATE", s.getName(), "新增学员：" + s.getName());
        return s.getId();
    }

    public void update(LoginUser op, Long id, StudentUpsertDTO dto) {
        Student s = scopeChecked(id, op);
        assertUpsert(op, dto, id);
        Student patch = new Student();
        patch.setId(id);
        applyUpsert(patch, dto);
        studentMapper.updateById(patch);
        logService.record(op, "STUDENT_UPDATE", s.getName(), "编辑学员档案：" + s.getName());
    }

    private void assertUpsert(LoginUser op, StudentUpsertDTO dto, Long editingId) {
        // 基础档案修改仅管理侧（PRD 权限矩阵：教练不能修改基础档案）
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分管长/超管可维护学员档案");
        }
        dictService.assertValid(com.gym.lesson.entity.DictItem.TYPE_PROJECT, dto.getProject());
        dictService.assertValid(com.gym.lesson.entity.DictItem.TYPE_LESSON_TYPE, dto.getLessonType());
        if (dto.getCoachId() != null && coachMapper.selectById(dto.getCoachId()) == null) {
            throw BusinessException.bad("所属教练不存在");
        }
        // 登录手机号占用校验：不能与其它账号/其它学员的登录号冲突
        if (dto.getAccountPhone() != null && !dto.getAccountPhone().isBlank()) {
            SysUser u = userService.getByUsername(dto.getAccountPhone());
            if (u != null && (editingId == null || !Objects.equals(u.getStudentId(), editingId))) {
                throw BusinessException.bad("该手机号已被其他账号使用：" + dto.getAccountPhone());
            }
            Long cnt = studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                    .eq(Student::getAccountPhone, dto.getAccountPhone())
                    .eq(Student::getIsArchived, 0)
                    .ne(editingId != null, Student::getId, editingId));
            if (cnt != null && cnt > 0) {
                throw BusinessException.bad("该手机号已被其他学员使用：" + dto.getAccountPhone());
            }
        }
    }

    private void applyUpsert(Student s, StudentUpsertDTO dto) {
        s.setName(dto.getName().trim());
        s.setBirthDate(dto.getBirthDate());
        s.setParentPhone(dto.getParentPhone().trim());
        s.setAccountPhone(dto.getAccountPhone());
        s.setProject(dto.getProject());
        s.setLessonCount(dto.getLessonCount());
        s.setExpireDate(dto.getExpireDate());
        s.setLessonType(dto.getLessonType());
        s.setRegistrationPrice(dto.getRegistrationPrice());
        s.setCoachId(dto.getCoachId());
        s.setRemark(dto.getRemark());
    }

    /** 删除 = 归档（逻辑删除）：历史消课/续费/调整留痕全部保留可追溯（PRD 4.3） */
    public void archive(LoginUser op, Long id) {
        Student s = mustExist(id);
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分管长/超管可删除学员");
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
     */
    @Transactional(rollbackFor = Exception.class)
    public RenewResultVO renew(LoginUser op, Long id, RenewDTO dto) {
        Student s = scopeChecked(id, op);
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分管长/超管可办理续费");
        }
        // 行锁读取，保证并发续费/消课下余额精确
        Student locked = studentMapper.selectByIdForUpdate(id);
        int before = locked.getLessonCount();
        int after = before + dto.getLessonCount();

        Student patch = new Student();
        patch.setId(id);
        patch.setLessonCount(after);
        if (dto.getExpireDate() != null) {
            patch.setExpireDate(dto.getExpireDate());
        }
        studentMapper.updateById(patch);

        RenewalRecord r = new RenewalRecord();
        r.setStudentId(id);
        r.setPrice(dto.getPrice());
        r.setLessonCount(dto.getLessonCount());
        r.setExpireDate(dto.getExpireDate());
        r.setRemark(dto.getRemark());
        r.setOperatorId(op.getId());
        renewalMapper.insert(r);

        logService.record(op, "RENEW", s.getName(), "续费 ¥" + dto.getPrice()
                + "，+" + dto.getLessonCount() + " 课时（" + before + "→" + after + "）");

        RenewResultVO vo = new RenewResultVO();
        vo.setStudentId(id);
        vo.setName(s.getName());
        vo.setBefore(before);
        vo.setAfter(after);
        vo.setPrice(dto.getPrice());
        vo.setLessonCount(dto.getLessonCount());
        vo.setExpireDate(dto.getExpireDate() == null
                ? s.getExpireDate().toString() : dto.getExpireDate().toString());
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
     * 教练仅可调整所带学员且单次 +1 以内（超权限由分管长操作，PRD 4.6 规则 4）。
     */
    @Transactional(rollbackFor = Exception.class)
    public AdjustResultVO adjust(LoginUser op, Long id, AdjustDTO dto) {
        if (dto.getDelta() == 0) {
            throw BusinessException.bad("调整量不能为 0");
        }
        // 原因必填的服务端兜底校验（Controller @NotBlank 之外的第二道防线）
        if (dto.getReason() == null || dto.getReason().isBlank()) {
            throw BusinessException.bad("调整原因不能为空");
        }
        Student s = scopeChecked(id, op);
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
            throw BusinessException.forbidden("仅分管长/超管可指派学员");
        }
        Coach c = coachMapper.selectById(coachId);
        if (c == null || c.getStatus() != 1) {
            throw BusinessException.bad("教练不存在或已停用");
        }
        List<Student> targets = studentMapper.selectBatchIds(studentIds);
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

    // ==================== 学员账号绑定（FR-03/13） ====================

    public String bindAccount(LoginUser op, Long id, String username) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分管长/超管可开通学员账号");
        }
        return userService.createStudentAccount(op, id, username);
    }
}
