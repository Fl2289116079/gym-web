package com.gym.lesson.service;

import cn.dev33.satoken.secure.BCrypt;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.RollbackDTO;
import com.gym.lesson.dto.SnapshotCreateDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.ScheduleBooking;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleClassStudent;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.ScheduleLesson;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.DataSnapshot;
import com.gym.lesson.entity.DictItem;
import com.gym.lesson.entity.GymBranch;
import com.gym.lesson.entity.LessonAdjustLog;
import com.gym.lesson.entity.PointLog;
import com.gym.lesson.entity.PointPreset;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.StudentCoach;
import com.gym.lesson.entity.SysConfig;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.ScheduleBookingMapper;
import com.gym.lesson.mapper.ScheduleClassMapper;
import com.gym.lesson.mapper.ScheduleClassStudentMapper;
import com.gym.lesson.mapper.ScheduleLeaveMapper;
import com.gym.lesson.mapper.ScheduleLessonMapper;
import com.gym.lesson.mapper.ScheduleLessonStudentMapper;
import com.gym.lesson.mapper.DataSnapshotMapper;
import com.gym.lesson.mapper.DictItemMapper;
import com.gym.lesson.mapper.GymBranchMapper;
import com.gym.lesson.mapper.LessonAdjustLogMapper;
import com.gym.lesson.mapper.PointLogMapper;
import com.gym.lesson.mapper.PointPresetMapper;
import com.gym.lesson.mapper.RenewalRecordMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.mapper.StudentCoachMapper;
import com.gym.lesson.mapper.SysConfigMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.RollbackResultVO;
import com.gym.lesson.vo.SnapshotOverviewVO;
import com.gym.lesson.vo.SnapshotVO;
import com.gym.lesson.vo.VersionLogVO;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 超管更新日志与版本数据存档/回档（v1.3.0）：
 * 1) 读取打包在 jar 内的更新日志（changelog/releases.json）；
 * 2) 维护全库业务数据 JSON 快照，最多保留 3 个版本（超出自动清理最早版本）；
 * 3) 数据回档由 gym.rollback-enabled 开关控制（默认关闭，待馆方明确回档口径后再开启）：
 *    开启后回档须二次校验当前超管密码、先自动留存当前数据以便撤销、在单一事务内恢复业务表
 *    （保留全部 SUPER_ADMIN 账号、data_snapshot、operation_log、student_backup_log），
 *    提交后使非超管的在线会话失效，强制重新登录。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemVersionService {

    /**
     * 当前版本号：每次发新版本分支时同步更新（2026-12-21 补），
     * 并给 changelog/releases.json 首条新增/更新对应版本的 current=true 条目——两处都改，
     * 否则更新日志页一直停在旧版本（v1.5.0 之后漏了六次）。
     */
    public static final String CURRENT_VERSION = "v1.10.1";
    /** 最多保留 3 个版本的数据快照（v1.3.0 需求） */
    public static final int MAX_SNAPSHOTS = 3;

    /** 独立 ObjectMapper：与 Web 层 JacksonConfig（Long 转字符串、non_null）解耦，快照序列化结构稳定 */
    private static final ObjectMapper SNAPSHOT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final DataSnapshotMapper snapshotMapper;
    private final GymBranchMapper branchMapper;
    private final CoachMapper coachMapper;
    private final StudentMapper studentMapper;
    private final RenewalRecordMapper renewalMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final LessonAdjustLogMapper adjustMapper;
    private final PointLogMapper pointLogMapper;
    private final PointPresetMapper pointPresetMapper;
    private final ScheduleClassMapper classMapper;
    private final ScheduleClassStudentMapper classStudentMapper;
    private final ScheduleLessonMapper lessonMapper;
    private final ScheduleLessonStudentMapper lessonStudentMapper;
    private final ScheduleLeaveMapper scheduleLeaveMapper;
    private final ScheduleBookingMapper scheduleBookingMapper;
    private final StudentCoachMapper studentCoachMapper;
    private final DictItemMapper dictMapper;
    private final SysConfigMapper configMapper;
    private final SysUserMapper userMapper;
    private final OperationLogService logService;

    @Value("${gym.rollback-enabled:false}")
    private boolean rollbackEnabled;

    public boolean isRollbackEnabled() {
        return rollbackEnabled;
    }

    /** 读取系统更新日志（仅超管） */
    public List<VersionLogVO> changelog(LoginUser op) {
        assertSuper(op);
        try (InputStream is = new ClassPathResource("changelog/releases.json").getInputStream()) {
            return SNAPSHOT_MAPPER.readValue(is, new TypeReference<>() {
            });
        } catch (IOException e) {
            throw new IllegalStateException("读取系统更新日志失败", e);
        }
    }

    /** 查询保留的数据版本快照与回档开关状态（倒序，至多 3 条；仅超管） */
    public SnapshotOverviewVO snapshotOverview(LoginUser op) {
        assertSuper(op);
        List<SnapshotVO> list = snapshotMapper.selectList(new LambdaQueryWrapper<DataSnapshot>()
                        .select(DataSnapshot::getId, DataSnapshot::getVersionTag, DataSnapshot::getTitle,
                                DataSnapshot::getTriggerType, DataSnapshot::getSummaryJson,
                                DataSnapshot::getOperatorName, DataSnapshot::getCreatedAt)
                        .orderByDesc(DataSnapshot::getId))
                .stream().map(this::toVO).toList();
        SnapshotOverviewVO overview = new SnapshotOverviewVO();
        overview.setCurrentVersion(CURRENT_VERSION);
        overview.setMaxSnapshots(MAX_SNAPSHOTS);
        overview.setRollbackEnabled(rollbackEnabled);
        overview.setSnapshots(list);
        return overview;
    }

    /** 版本首次启动时自动留存一份版本数据快照（幂等，按 versionTag + triggerType=VERSION 判定） */
    @Transactional(rollbackFor = Exception.class)
    public void ensureVersionSnapshot() {
        long exists = snapshotMapper.selectCount(new LambdaQueryWrapper<DataSnapshot>()
                .eq(DataSnapshot::getVersionTag, CURRENT_VERSION)
                .eq(DataSnapshot::getTriggerType, DataSnapshot.TRIGGER_VERSION));
        if (exists > 0) {
            return;
        }
        saveSnapshot(CURRENT_VERSION, CURRENT_VERSION + " 版本自动存档", DataSnapshot.TRIGGER_VERSION, "系统", Set.of());
        log.info("已为版本 {} 创建自动数据存档（保留上限 {} 个版本）", CURRENT_VERSION, MAX_SNAPSHOTS);
    }

    /** 超管手工创建一个数据版本快照（保留上限 3 个，自动清理最早版本） */
    @Transactional(rollbackFor = Exception.class)
    public SnapshotVO createManualSnapshot(LoginUser op, SnapshotCreateDTO dto) {
        assertSuper(op);
        String title = (dto != null && dto.getTitle() != null && !dto.getTitle().isBlank())
                ? dto.getTitle().trim()
                : CURRENT_VERSION + " 手工存档";
        String operator = op.getRealName() == null ? op.getUsername() : op.getRealName();
        DataSnapshot saved = saveSnapshot(CURRENT_VERSION, title, DataSnapshot.TRIGGER_MANUAL, operator, Set.of());
        logService.record(op, "SNAPSHOT_CREATE", saved.getVersionTag(), "创建数据存档：" + saved.getTitle());
        return toVO(saved);
    }

    /**
     * 超管凭密码确认回档到指定数据版本快照：
     * 1) 校验回档开关（gym.rollback-enabled）已开启；
     * 2) 校验当前登录超管的密码；
     * 3) 反序列化校验快照内容完整；
     * 4) 回档前自动保存一份当前数据（PRE_ROLLBACK，保留上限仍为 3 且不删目标快照）；
     * 5) 单事务内清空并按原 ID 恢复全部业务表（保留全部 SUPER_ADMIN 账号、data_snapshot、operation_log、student_backup_log）；
     * 6) 记操作日志，事务提交后使所有非超管在线会话失效。
     */
    @Transactional(rollbackFor = Exception.class)
    public RollbackResultVO rollback(LoginUser op, Long snapshotId, RollbackDTO dto) {
        assertSuper(op);
        if (!rollbackEnabled) {
            throw BusinessException.forbidden("数据回档功能暂未开启，请确认回档口径后通过服务端配置 GYM_ROLLBACK_ENABLED=true 启用");
        }
        if (dto == null || dto.getPassword() == null || dto.getPassword().isBlank()) {
            throw BusinessException.bad("请输入超级管理员密码以确认回档");
        }
        SysUser superUser = userMapper.selectById(op.getId());
        if (superUser == null || !RoleConst.SUPER_ADMIN.equals(superUser.getRole())
                || !BCrypt.checkpw(dto.getPassword(), superUser.getPassword())) {
            throw BusinessException.bad("超级管理员密码不正确，已取消回档");
        }
        DataSnapshot snap = snapshotMapper.selectById(snapshotId);
        if (snap == null) {
            throw BusinessException.bad("目标数据版本不存在或已被清理");
        }

        SnapshotPayload payload = parsePayload(snap.getPayloadJson());

        // 回档前先留存当前状态，避免误操作后无法撤销；裁剪时保护目标快照与本条保护快照
        String operator = op.getRealName() == null ? op.getUsername() : op.getRealName();
        saveSnapshot(CURRENT_VERSION, "回档至「" + snap.getTitle() + "」前自动保护",
                DataSnapshot.TRIGGER_PRE_ROLLBACK, operator, Set.of(snapshotId));

        // 1) 清空业务表（无外键约束，顺序清晰）
        lessonStudentMapper.delete(null);
        lessonMapper.delete(null);
        scheduleBookingMapper.delete(null);
        scheduleLeaveMapper.delete(null);
        classStudentMapper.delete(null);
        classMapper.delete(null);
        pointLogMapper.delete(null);
        pointPresetMapper.delete(null);
        consumptionMapper.delete(null);
        renewalMapper.delete(null);
        adjustMapper.delete(null);
        // 学员-教练归属先于学员清空（v1.4.0）
        studentCoachMapper.delete(null);
        studentMapper.delete(null);
        coachMapper.delete(null);
        dictMapper.delete(null);
        configMapper.delete(null);
        branchMapper.delete(null);
        // 保留全部 SUPER_ADMIN 账号，只恢复分馆长 / 教练 / 学员账号，防止回档导致超管密码失效或被锁死
        List<SysUser> currentSupers = userMapper.selectList(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getRole, RoleConst.SUPER_ADMIN));
        Set<Long> superIds = currentSupers.stream().map(SysUser::getId).collect(Collectors.toSet());
        Set<String> superUsernames = currentSupers.stream().map(SysUser::getUsername).collect(Collectors.toSet());
        userMapper.delete(new LambdaQueryWrapper<SysUser>().ne(SysUser::getRole, RoleConst.SUPER_ADMIN));

        // 2) 按原 ID 还原全部快照记录
        for (GymBranch b : safeList(payload.getBranches())) {
            branchMapper.insert(b);
        }
        for (DictItem d : safeList(payload.getDictItems())) {
            dictMapper.insert(d);
        }
        for (SysConfig c : safeList(payload.getConfigs())) {
            configMapper.insert(c);
        }
        for (Coach c : safeList(payload.getCoaches())) {
            coachMapper.insert(c);
        }
        for (Student s : safeList(payload.getStudents())) {
            studentMapper.insert(s);
        }
        for (StudentCoach sc : safeList(payload.getStudentCoaches())) {
            studentCoachMapper.insert(sc);
        }
        // v1.3.0 及更早的快照没有归属表：学员只靠 coach_id 关联，读归属时的兜底逻辑会按它认，不必补数据
        for (SysUser u : safeList(payload.getUsers())) {
            if (RoleConst.SUPER_ADMIN.equals(u.getRole())) {
                continue;
            }
            if (superIds.contains(u.getId()) || superUsernames.contains(u.getUsername())) {
                continue;
            }
            userMapper.insert(u);
        }
        for (RenewalRecord r : safeList(payload.getRenewals())) {
            renewalMapper.insert(r);
        }
        for (ConsumptionRecord r : safeList(payload.getConsumptions())) {
            consumptionMapper.insert(r);
        }
        for (LessonAdjustLog a : safeList(payload.getAdjustLogs())) {
            adjustMapper.insert(a);
        }
        for (PointLog p : safeList(payload.getPointLogs())) {
            pointLogMapper.insert(p);
        }
        for (PointPreset pp : safeList(payload.getPointPresets())) {
            pointPresetMapper.insert(pp);
        }
        // v1.5.0 课表：更早的快照里这些表为空，不恢复
        for (ScheduleClass sc : safeList(payload.getClasses())) {
            classMapper.insert(sc);
        }
        for (ScheduleClassStudent scs : safeList(payload.getClassStudents())) {
            classStudentMapper.insert(scs);
        }
        for (ScheduleLesson sl : safeList(payload.getLessons())) {
            lessonMapper.insert(sl);
        }
        for (ScheduleLessonStudent sls : safeList(payload.getLessonStudents())) {
            lessonStudentMapper.insert(sls);
        }
        for (ScheduleLeave sl : safeList(payload.getLeaves())) {
            scheduleLeaveMapper.insert(sl);
        }
        for (ScheduleBooking sb : safeList(payload.getBookings())) {
            scheduleBookingMapper.insert(sb);
        }

        int studentCount = safeList(payload.getStudents()).size();
        int consumptionCount = safeList(payload.getConsumptions()).size();
        int renewalCount = safeList(payload.getRenewals()).size();
        logService.record(op, "DATA_ROLLBACK", snap.getVersionTag(),
                "回档至「" + snap.getTitle() + "」（快照 #" + snap.getId()
                        + "，恢复 " + studentCount + " 名学员 / " + consumptionCount + " 条消课 / " + renewalCount + " 条续费）");

        // 事务提交后使所有非超管在线会话失效，防止旧会话里缓存的 coachId / studentId 与回档后数据错位
        scheduleLogoutNonSuperSessions(superIds);

        RollbackResultVO vo = new RollbackResultVO();
        vo.setSnapshotId(snap.getId());
        vo.setVersionTag(snap.getVersionTag());
        vo.setTitle(snap.getTitle());
        vo.setStudentCount(studentCount);
        vo.setConsumptionCount(consumptionCount);
        vo.setRenewalCount(renewalCount);
        return vo;
    }

    // ==================== 内部工具 ====================

    private void scheduleLogoutNonSuperSessions(Set<Long> superIds) {
        Runnable action = () -> logoutNonSuperSessions(superIds);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private void logoutNonSuperSessions(Set<Long> superIds) {
        try {
            List<String> keys = StpUtil.searchTokenValue("", 0, -1, false);
            if (keys == null || keys.isEmpty()) {
                return;
            }
            Set<Object> loginIds = new HashSet<>();
            for (String key : keys) {
                int idx = key.lastIndexOf(':');
                String token = idx >= 0 ? key.substring(idx + 1) : key;
                Object loginId = StpUtil.getLoginIdByToken(token);
                if (loginId != null) {
                    loginIds.add(loginId);
                }
            }
            for (Object loginId : loginIds) {
                try {
                    long uid = Long.parseLong(String.valueOf(loginId));
                    if (!superIds.contains(uid)) {
                        StpUtil.logout(loginId);
                    }
                } catch (NumberFormatException ignored) {
                    StpUtil.logout(loginId);
                }
            }
        } catch (Exception e) {
            log.warn("回档后清理在线会话出现异常：{}", e.getMessage());
        }
    }

    private DataSnapshot saveSnapshot(String versionTag, String title, String triggerType,
                                      String operatorName, Set<Long> protectedIds) {
        SnapshotPayload payload = capturePayload();
        Map<String, Integer> summary = new LinkedHashMap<>();
        summary.put("students", (int) payload.getStudents().stream()
                .filter(s -> s.getIsArchived() == null || s.getIsArchived() == 0).count());
        summary.put("consumptions", payload.getConsumptions().size());
        summary.put("renewals", payload.getRenewals().size());
        summary.put("pointLogs", payload.getPointLogs().size());
        summary.put("coaches", payload.getCoaches().size());
        summary.put("classes", payload.getClasses().size());

        DataSnapshot snap = new DataSnapshot();
        snap.setVersionTag(versionTag);
        snap.setTitle(title);
        snap.setTriggerType(triggerType);
        snap.setOperatorName(operatorName);
        try {
            snap.setSummaryJson(SNAPSHOT_MAPPER.writeValueAsString(summary));
            snap.setPayloadJson(SNAPSHOT_MAPPER.writeValueAsString(payload));
        } catch (IOException e) {
            throw new IllegalStateException("序列化数据快照失败", e);
        }
        snapshotMapper.insert(snap);
        Set<Long> keep = new HashSet<>(protectedIds);
        keep.add(snap.getId());
        pruneOldSnapshots(keep);
        return snapshotMapper.selectById(snap.getId());
    }

    /** 仅保留最近 3 个版本的数据快照；优先删除最早且不在 protectedIds 中的记录 */
    private void pruneOldSnapshots(Set<Long> protectedIds) {
        List<DataSnapshot> all = snapshotMapper.selectList(new LambdaQueryWrapper<DataSnapshot>()
                .select(DataSnapshot::getId)
                .orderByAsc(DataSnapshot::getId));
        int excess = all.size() - MAX_SNAPSHOTS;
        if (excess <= 0) {
            return;
        }
        List<Long> toDelete = all.stream()
                .map(DataSnapshot::getId)
                .filter(id -> !protectedIds.contains(id))
                .limit(excess)
                .toList();
        if (!toDelete.isEmpty()) {
            snapshotMapper.deleteBatchIds(toDelete);
        }
    }

    private SnapshotPayload capturePayload() {
        SnapshotPayload p = new SnapshotPayload();
        p.setBranches(branchMapper.selectList(new LambdaQueryWrapper<GymBranch>().orderByAsc(GymBranch::getId)));
        p.setDictItems(dictMapper.selectList(new LambdaQueryWrapper<DictItem>().orderByAsc(DictItem::getId)));
        p.setConfigs(configMapper.selectList(null));
        p.setCoaches(coachMapper.selectList(new LambdaQueryWrapper<Coach>().orderByAsc(Coach::getId)));
        p.setStudents(studentMapper.selectList(new LambdaQueryWrapper<Student>().orderByAsc(Student::getId)));
        p.setUsers(userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .ne(SysUser::getRole, RoleConst.SUPER_ADMIN)
                .orderByAsc(SysUser::getId)));
        p.setRenewals(renewalMapper.selectList(new LambdaQueryWrapper<RenewalRecord>().orderByAsc(RenewalRecord::getId)));
        p.setConsumptions(consumptionMapper.selectList(new LambdaQueryWrapper<ConsumptionRecord>().orderByAsc(ConsumptionRecord::getId)));
        p.setAdjustLogs(adjustMapper.selectList(new LambdaQueryWrapper<LessonAdjustLog>().orderByAsc(LessonAdjustLog::getId)));
        p.setPointLogs(pointLogMapper.selectList(new LambdaQueryWrapper<PointLog>().orderByAsc(PointLog::getId)));
        p.setPointPresets(pointPresetMapper.selectList(new LambdaQueryWrapper<PointPreset>().orderByAsc(PointPreset::getId)));
        p.setClasses(classMapper.selectList(new LambdaQueryWrapper<ScheduleClass>().orderByAsc(ScheduleClass::getId)));
        p.setClassStudents(classStudentMapper.selectList(new LambdaQueryWrapper<ScheduleClassStudent>().orderByAsc(ScheduleClassStudent::getId)));
        p.setLessons(lessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>().orderByAsc(ScheduleLesson::getId)));
        p.setLessonStudents(lessonStudentMapper.selectList(new LambdaQueryWrapper<ScheduleLessonStudent>().orderByAsc(ScheduleLessonStudent::getId)));
        p.setLeaves(scheduleLeaveMapper.selectList(new LambdaQueryWrapper<ScheduleLeave>().orderByAsc(ScheduleLeave::getId)));
        p.setBookings(scheduleBookingMapper.selectList(new LambdaQueryWrapper<ScheduleBooking>().orderByAsc(ScheduleBooking::getId)));
        p.setStudentCoaches(studentCoachMapper.selectList(new LambdaQueryWrapper<StudentCoach>().orderByAsc(StudentCoach::getId)));
        return p;
    }

    private SnapshotPayload parsePayload(String json) {
        if (json == null || json.isBlank()) {
            throw BusinessException.bad("快照数据损坏，无法回档");
        }
        try {
            return SNAPSHOT_MAPPER.readValue(json, SnapshotPayload.class);
        } catch (IOException e) {
            throw BusinessException.bad("快照数据解析失败，已中止回档");
        }
    }

    private SnapshotVO toVO(DataSnapshot s) {
        SnapshotVO vo = new SnapshotVO();
        vo.setId(s.getId());
        vo.setVersionTag(s.getVersionTag());
        vo.setTitle(s.getTitle());
        vo.setTriggerType(s.getTriggerType());
        vo.setOperatorName(s.getOperatorName());
        vo.setCreatedAt(s.getCreatedAt());
        if (s.getSummaryJson() != null && !s.getSummaryJson().isBlank()) {
            try {
                vo.setSummary(SNAPSHOT_MAPPER.readValue(s.getSummaryJson(), new TypeReference<>() {
                }));
            } catch (IOException e) {
                vo.setSummary(Map.of());
            }
        } else {
            vo.setSummary(Map.of());
        }
        return vo;
    }

    private void assertSuper(LoginUser op) {
        if (!RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            throw BusinessException.forbidden("仅超级管理员可访问更新日志与版本回档");
        }
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    @Data
    public static class SnapshotPayload {
        private List<GymBranch> branches;
        private List<DictItem> dictItems;
        private List<SysConfig> configs;
        private List<Coach> coaches;
        private List<Student> students;
        private List<SysUser> users;
        private List<RenewalRecord> renewals;
        private List<ConsumptionRecord> consumptions;
        private List<LessonAdjustLog> adjustLogs;
        private List<PointLog> pointLogs;
        private List<PointPreset> pointPresets;
        /** 周课表相关六张表（v1.5.0 起；更早的快照里为空） */
        private List<ScheduleClass> classes;
        private List<ScheduleClassStudent> classStudents;
        private List<ScheduleLesson> lessons;
        private List<ScheduleLessonStudent> lessonStudents;
        private List<ScheduleLeave> leaves;
        private List<ScheduleBooking> bookings;
        /** 学员-教练归属（v1.4.0 起；更早的快照里为空） */
        private List<StudentCoach> studentCoaches;
    }
}
