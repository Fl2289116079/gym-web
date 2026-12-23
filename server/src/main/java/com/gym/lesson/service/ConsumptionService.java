package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.AlertUtil;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.LessonHours;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Notification;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.ScheduleLessonStudentMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.ConsumeResultVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.PrecheckItemVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 消课（PRD FR-07 核心 / FR-09）。
 *
 * 并发与事务红线（AGENTS §4.1）：
 * 1. 整批一个事务，任一学员课时不足 → 整批回滚（继承单机版语义）；
 * 2. 先 SELECT FOR UPDATE 锁行再扣减，保证 before/after 快照精确；
 * 3. 扣减用条件更新（AND lesson_count >= 本次消课数）做数据库层兜底，防并发超扣。
 *
 * 记录口径（v1.2.0）：一次签到写一条消课记录，lesson_count 记这次扣了几节课。
 * 「消课人次」= 记录条数（一人一次消 2 节仍只计 1 人次），「消课总课时」= lesson_count 求和。
 * 不限次卡学员照常签到（只记出勤、不扣课时，同样发放每日上课积分）。
 *
 * v1.5.0 起选了班的学员在下课后由系统自动签到（来源 AUTO，见 ScheduleAutoSignService），批量消课留给没排课的学员。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsumptionService {

    private final StudentMapper studentMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final ScheduleLessonStudentMapper lessonStudentMapper;
    private final ConfigService configService;
    private final OperationLogService logService;
    private final PointService pointService;
    private final StudentService studentService;
    private final ScheduleService scheduleService;
    private final NotificationService notificationService;

    // ==================== 预检（确认弹窗数据） ====================

    /**
     * 批量消课前预检：返回每人剩余课时、当日已消课次数、三档预警
     * （PRD 4.7.1 规则 4：当日重复消课在确认弹窗提示，不硬性禁止）。
     */
    public List<PrecheckItemVO> precheck(List<Long> studentIds, LoginUser op) {
        if (studentIds == null || studentIds.isEmpty()) {
            throw BusinessException.bad("未选择任何学员");
        }
        int low = configService.lowLessonThreshold();
        int near = configService.nearExpireDays();
        List<PrecheckItemVO> items = new ArrayList<>();
        for (Long id : studentIds.stream().distinct().toList()) {
            Student s = scopeCheckedStudent(id, op);
            PrecheckItemVO v = new PrecheckItemVO();
            v.setStudentId(s.getId());
            v.setName(s.getName());
            v.setProject(s.getProject());
            v.setLessonCount(s.getLessonCount());
            v.setUnlimited(s.hasUnlimitedCard());
            v.setTodayCount(consumptionMapper.countBetweenForStudent(
                    s.getId(), AlertUtil.todayStart(), AlertUtil.tomorrowStart()));
            v.setPointReward(pointService.dailyRewardPreview(s));
            v.setSufficient(s.hasUnlimitedCard() || LessonHours.nvl(s.getLessonCount()).compareTo(BigDecimal.ZERO) > 0);
            // v1.5.0：选了班的学员下课后会自动签到，提示一下免得再手工消一遍
            v.setScheduleToday(scheduleService.todayHint(s));
            AlertUtil.Alerts a = AlertUtil.of(s.getLessonCount(), s.getExpireDate(), low, near, s.hasUnlimitedCard());
            v.setLowLesson(a.lowLesson);
            v.setNearExpire(a.nearExpire);
            v.setExpired(a.expired);
            items.add(v);
        }
        return items;
    }

    // ==================== 批量消课 ====================

    /**
     * 批量消课（一次签到）：每人按各自本次消课数扣减（缺省 1 节），不限次学员只签到不扣课时。
     * 事务原子性：任一学员课时不足 → 整批失败回滚，明确提示不足者名单（单机版语义）。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<ConsumeResultVO> consumeBatch(BatchConsumeDTO dto, LoginUser op) {
        // id → 本次消课数；TreeMap 按 id 升序，全批以固定顺序加锁，避免两批交错持锁造成死锁
        Map<Long, BigDecimal> plan = resolvePlan(dto);

        // 第一遍：锁行校验，收集课时不足名单（整批预检后统一报错，提示更清晰）
        List<Student> locked = new ArrayList<>(plan.size());
        List<String> insufficient = new ArrayList<>();
        for (Long id : plan.keySet()) {
            Student s = studentMapper.selectByIdForUpdate(id);
            if (s == null || s.getIsArchived() == 1) {
                throw BusinessException.bad("学员不存在或已归档（ID=" + id + "）");
            }
            // 行锁读到的可能是预检之后才改成不限次的档案：一律以加锁后的行判断卡类型
            locked.add(s);
            if (!s.hasUnlimitedCard() && LessonHours.nvl(s.getLessonCount()).compareTo(plan.get(id)) < 0) {
                insufficient.add(s.getName() + "（剩余 " + LessonHours.fmt(s.getLessonCount())
                        + "，本次消 " + LessonHours.fmt(plan.get(id)) + "）");
            }
        }
        if (!insufficient.isEmpty()) {
            throw BusinessException.bad("学员「" + String.join("、", insufficient)
                    + "」剩余课时不足，请先续费或减少本次消课数");
        }

        // 第二遍：逐人扣减 + 写消课记录（同一事务）
        List<ConsumeResultVO> results = new ArrayList<>(locked.size());
        BigDecimal totalLessons = BigDecimal.ZERO;
        for (Student s : locked) {
            boolean unlimited = s.hasUnlimitedCard();
            BigDecimal count = unlimited ? BigDecimal.ZERO : plan.get(s.getId());
            BigDecimal before = unlimited ? BigDecimal.ZERO : LessonHours.nvl(s.getLessonCount());
            if (!unlimited) {
                int rows = studentMapper.decrementLesson(s.getId(), count);
                if (rows != 1) {
                    // 行锁下仍失败视为并发异常，整体回滚
                    throw BusinessException.bad("学员「" + s.getName() + "」课时扣减失败，本次操作已回滚");
                }
            }
            ConsumptionRecord r = new ConsumptionRecord();
            r.setStudentId(s.getId());
            // 任课教练：教练身份发起（教练角色，或兼任教练的分馆长）时为其本人；纯管理侧发起时留空
            r.setCoachId(op.isCoach() ? op.getCoachId() : null);
            r.setBeforeCount(before);
            r.setAfterCount(unlimited ? BigDecimal.ZERO : before.subtract(count));
            r.setLessonCount(count);
            r.setLessonType(s.getLessonType());
            r.setProject(s.getProject());
            r.setOperatorId(op.getId());
            r.setSource(ConsumptionRecord.SOURCE_BATCH);
            // 记录跟着学员的分馆走：超管跨馆消课时不落到超管自己的分馆
            r.setBranchId(s.getBranchId() == null ? BranchScope.of(op) : s.getBranchId());
            consumptionMapper.insert(r);
            // 每日上课积分与消课同一事务：每自然日首次消课 +300，当天再次消课不重复（PRD 4.13 规则 2）。
            // 此时已持有学员行锁，满足发放入口的前置条件（PRD 6.5.7）；整批回滚时积分一并回滚。
            int points = pointService.awardDaily(s, r.getId(), op);
            // v1.10.0（V1.10.0 需求文档）：请假与手动消课冲突时以消课为准——
            // 学员今天已被记档为「请假」的课次行改回「已签到」并挂到这条记录上，学员端随之显示正常上课；
            // 还没下课处理的「待处理请假」留给下课后的自动签到按这条记录覆盖（不再重复扣课时）
            markLeaveRowsConsumed(s.getId(), r.getId());

            ConsumeResultVO vo = new ConsumeResultVO();
            vo.setStudentId(s.getId());
            vo.setName(s.getName());
            vo.setUnlimited(unlimited);
            vo.setCount(count);
            vo.setBefore(before);
            vo.setAfter(unlimited ? BigDecimal.ZERO : before.subtract(count));
            vo.setPointDelta(points);
            results.add(vo);
            totalLessons = totalLessons.add(count);
        }

        logService.record(op, "CONSUME_BATCH", locked.size() + " 名学员",
                "批量消课 " + locked.size() + " 人（" + LessonHours.fmt(totalLessons) + " 节）："
                        + String.join("、", locked.stream().map(ConsumptionService::label).toList()));
        return results;
    }

    /** 记录里展示的学员名：不限次学员加后缀，便于一眼区分（PRD 4.7.1） */
    public static String label(Student s) {
        return s.hasUnlimitedCard() ? s.getName() + "（不限次）" : s.getName();
    }

    /**
     * v1.10.0「以教练消课为准」：把该学员今天已被自动签到按请假记档的课次行（下课处理时学员请了假）
     * 改回「已签到」，挂到本次手动消课记录上；学员端课程列表以名单行为准，随之从「已请假」变回正常上课。
     * 与扣减、积分发放同一事务，整体回滚时一并还原。
     */
    private void markLeaveRowsConsumed(Long studentId, Long recordId) {
        LocalDate today = LocalDate.now();
        List<ScheduleLessonStudent> rows = lessonStudentMapper.selectList(new LambdaQueryWrapper<ScheduleLessonStudent>()
                .eq(ScheduleLessonStudent::getStudentId, studentId)
                .eq(ScheduleLessonStudent::getLessonDate, today)
                .eq(ScheduleLessonStudent::getStatus, ScheduleLessonStudent.STATUS_LEAVE));
        for (ScheduleLessonStudent row : rows) {
            lessonStudentMapper.update(null, new LambdaUpdateWrapper<ScheduleLessonStudent>()
                    .eq(ScheduleLessonStudent::getId, row.getId())
                    .set(ScheduleLessonStudent::getStatus, ScheduleLessonStudent.STATUS_SIGNED)
                    .set(ScheduleLessonStudent::getConsumptionId, recordId)
                    .set(ScheduleLessonStudent::getMessage, "教练已手动消课，按消课计"));
        }
    }

    // ==================== 撤回手动消课记录（v2.2.0，V2.2.0 需求文档） ====================

    /**
     * 撤回手动消课记录：消课记录页对「批量消课」产生的记录直接撤回——退回当时扣的课时、
     * 扣回当日发的上课积分、删除该条记录；与补记请假（{@code leaveByRecord}，自动签到记录专用）并列。
     * 手动消课没有课次关联（scheduleLessonId 为空），无需把课次名单改记请假；但 v1.10.0
     * 「以教练消课为准」会把当天请假名单行挂到这条记录上（{@link #markLeaveRowsConsumed}），
     * 撤回时把这些行还原为「请假」，学员端随之恢复请假显示。教练限所带学员，管理侧按分馆。
     *
     * @return 提示文案（退回的课时 / 积分），前端直接展示
     */
    @Transactional(rollbackFor = Exception.class)
    public String revokeBatch(LoginUser op, Long recordId) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员不能使用该功能");
        }
        ConsumptionRecord r = consumptionMapper.selectById(recordId);
        if (r == null) {
            throw BusinessException.bad("消课记录不存在或已删除");
        }
        if (!ConsumptionRecord.SOURCE_BATCH.equals(r.getSource())) {
            throw BusinessException.bad("该条记录不是手动消课产生的，无法撤回（自动签到记录请用「补记请假」）");
        }
        // 数据范围先行：教练仅所带学员，管理侧按分馆（复用学员范围校验）；再行锁保证退课时并发安全
        studentService.scopeChecked(r.getStudentId(), op);
        Student s = studentMapper.selectByIdForUpdate(r.getStudentId());
        if (s == null) {
            throw BusinessException.bad("学员不存在，无法撤回");
        }

        BigDecimal lessonsBack = BigDecimal.ZERO;
        if (r.getLessonCount() != null && r.getLessonCount().compareTo(BigDecimal.ZERO) > 0) {
            studentMapper.incrementLesson(s.getId(), r.getLessonCount());
            lessonsBack = r.getLessonCount();
        }
        // 积分与消课同一口径收放：按记录找回当日那笔发放流水扣回（余额不足只扣剩余，见 PointService）
        int pointsBack = pointService.reverseDailyAward(s, r.getId(), op, "撤回消课，退回上课积分");
        consumptionMapper.deleteById(r.getId());
        int restoredRows = restoreLeaveRows(r.getId());

        StringBuilder notify = new StringBuilder("你的一条消课记录已被撤回");
        if (lessonsBack.compareTo(BigDecimal.ZERO) > 0) {
            notify.append("，退回 ").append(LessonHours.fmt(lessonsBack)).append(" 节课时");
        }
        if (pointsBack > 0) {
            notify.append("、退回 ").append(pointsBack).append(" 积分");
        }
        if (restoredRows > 0) {
            notify.append("；相关课次恢复为请假");
        }
        notificationService.toStudent(s.getId(), Notification.TYPE_LEAVE, "消课已撤回", notify.toString(), "/h5/records");
        logService.record(op, "CONSUME_REVOKE", s.getName(), "撤回手动消课记录：" + s.getName()
                + (r.getProject() == null ? "" : " " + r.getProject())
                + (lessonsBack.compareTo(BigDecimal.ZERO) > 0 ? "，退回课时 " + LessonHours.fmt(lessonsBack) : "")
                + (pointsBack > 0 ? "，退回积分 " + pointsBack : "")
                + (restoredRows > 0 ? "，还原请假名单行 " + restoredRows + " 条" : ""));

        StringBuilder msg = new StringBuilder("已撤回「").append(s.getName()).append("」的手动消课记录");
        if (lessonsBack.compareTo(BigDecimal.ZERO) > 0) {
            msg.append("，退回 ").append(LessonHours.fmt(lessonsBack)).append(" 节课时");
        }
        if (pointsBack > 0) {
            msg.append("、退回 ").append(pointsBack).append(" 积分");
        }
        return msg.toString();
    }

    /**
     * 撤回手动消课时，把 v1.10.0「以消课为准」翻成「已签到」并挂在这条记录上的请假名单行
     * 还原为「请假」（行上挂的只会是 {@link #markLeaveRowsConsumed} 翻转的那些，按记录 ID 定位精确）。
     *
     * @return 还原的名单行数（0 = 这条记录没有翻转过请假行）
     */
    private int restoreLeaveRows(Long recordId) {
        List<ScheduleLessonStudent> rows = lessonStudentMapper.selectList(new LambdaQueryWrapper<ScheduleLessonStudent>()
                .eq(ScheduleLessonStudent::getConsumptionId, recordId)
                .eq(ScheduleLessonStudent::getStatus, ScheduleLessonStudent.STATUS_SIGNED));
        for (ScheduleLessonStudent row : rows) {
            lessonStudentMapper.update(null, new LambdaUpdateWrapper<ScheduleLessonStudent>()
                    .eq(ScheduleLessonStudent::getId, row.getId())
                    .set(ScheduleLessonStudent::getStatus, ScheduleLessonStudent.STATUS_LEAVE)
                    .set(ScheduleLessonStudent::getConsumptionId, null)
                    .set(ScheduleLessonStudent::getMessage, ""));
        }
        return rows.size();
    }

    /**
     * 把请求归一成「学员 ID → 本次消课数」。items 优先；只传 studentIds 时每人 1 节。
     * 同一学员重复出现时取第一条，后续的忽略。消课数支持 0.5 步进（v1.9.0，按小时计课）。
     */
    private Map<Long, BigDecimal> resolvePlan(BatchConsumeDTO dto) {
        Map<Long, BigDecimal> plan = new TreeMap<>();
        if (dto == null) {
            throw BusinessException.bad("未选择任何学员");
        }
        if (dto.getItems() != null && !dto.getItems().isEmpty()) {
            for (BatchConsumeDTO.ConsumeItem item : dto.getItems()) {
                if (item.getStudentId() == null) {
                    throw BusinessException.bad("缺少学员 ID");
                }
                BigDecimal count = item.getCount() == null ? BigDecimal.ONE : item.getCount();
                if (count.compareTo(LessonHours.HALF) < 0 || count.compareTo(new BigDecimal("99")) > 0
                        || !LessonHours.isHalfStep(count)) {
                    throw BusinessException.bad("本次消课数须为 0.5–99 的数，且按 0.5 递增（如 1、1.5、2）");
                }
                plan.putIfAbsent(item.getStudentId(), count);
            }
        } else if (dto.getStudentIds() != null) {
            for (Long id : dto.getStudentIds()) {
                if (id != null) {
                    plan.putIfAbsent(id, BigDecimal.ONE);
                }
            }
        }
        if (plan.isEmpty()) {
            throw BusinessException.bad("未选择任何学员");
        }
        return plan;
    }

    // ==================== 记录查询（FR-09） ====================

    /** 分页查询：教练限定所带学员；学员限定本人 */
    public PageResult<ConsumptionVO> page(RecordQueryDTO q, LoginUser op) {
        applyScope(q, op);
        normalizeTimeRange(q);
        applyAlertThresholds(q);
        com.baomidou.mybatisplus.core.metadata.IPage<ConsumptionVO> page = consumptionMapper.pageQuery(
                Page.of(q.safePageNum(), q.safePageSize()), q);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /** 导出用：不分页全量（同查询条件） */
    public List<ConsumptionVO> listForExport(RecordQueryDTO q, LoginUser op) {
        applyScope(q, op);
        normalizeTimeRange(q);
        applyAlertThresholds(q);
        return consumptionMapper.listQuery(q);
    }

    /** 今日已消课人次：一次签到计 1 人次（教练视角=本人所带；管理侧=全馆） */
    public long todayCount(LoginUser op) {
        if (RoleConst.COACH.equals(op.getRole()) || RoleConst.STUDENT.equals(op.getRole())) {
            RecordQueryDTO q = new RecordQueryDTO();
            applyScope(q, op);
            q.setStartTime(AlertUtil.todayStart());
            q.setEndTime(AlertUtil.tomorrowStart());
            return consumptionMapper.listQuery(q).size();
        }
        return consumptionMapper.countBetween(AlertUtil.todayStart(), AlertUtil.tomorrowStart());
    }

    private void applyScope(RecordQueryDTO q, LoginUser op) {
        switch (op.getRole()) {
            case RoleConst.COACH -> q.setScopeCoachId(studentService.requireCoachProfile(op));
            case RoleConst.STUDENT -> {
                if (q.getStudentId() != null && !Objects.equals(q.getStudentId(), op.getStudentId())) {
                    throw BusinessException.forbidden("仅可查询本人记录");
                }
                q.setStudentId(op.getStudentId());
            }
            default -> { }
        }
    }

    /** 日期闭区间 → [start 00:00, end+1 00:00) 半开区间 */
    private void normalizeTimeRange(RecordQueryDTO q) {
        if (q.getStart() != null) {
            q.setStartTime(q.getStart().atStartOfDay());
        }
        if (q.getEnd() != null) {
            q.setEndTime(q.getEnd().plusDays(1).atStartOfDay());
        }
    }

    /**
     * 「仅预警学员」的口径参数（v1.4.0）：与学员列表 alertOnly 过滤、DashboardService 预警统计同一套阈值。
     * 前端即使伪造这两个字段也会被这里覆盖，预警口径只认服务端配置。
     */
    private void applyAlertThresholds(RecordQueryDTO q) {
        q.setLowLessonThreshold(configService.lowLessonThreshold());
        q.setNearExpireDeadline(java.time.LocalDate.now().plusDays(configService.nearExpireDays()));
    }

    /** 数据范围校验：教练仅所带学员，学员仅本人，管理侧放行 */
    public Student scopeCheckedStudent(Long id, LoginUser op) {
        return studentService.scopeChecked(id, op);
    }
}
