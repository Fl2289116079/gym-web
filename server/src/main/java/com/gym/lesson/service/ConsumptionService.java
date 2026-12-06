package com.gym.lesson.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.AlertUtil;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.ConsumeResultVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.PrecheckItemVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 消课（PRD FR-07 核心 / FR-09）。
 *
 * 并发与事务红线（AGENTS §4.1）：
 * 1. 整批一个事务，任一学员课时不足 → 整批回滚（继承单机版语义）；
 * 2. 先 SELECT FOR UPDATE 锁行再扣减，保证 before/after 快照精确；
 * 3. 扣减用条件更新（AND lesson_count > 0）做数据库层兜底，防并发超扣。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsumptionService {

    private final StudentMapper studentMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final ConfigService configService;
    private final OperationLogService logService;
    private final PointService pointService;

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
        for (Long id : studentIds) {
            Student s = scopeCheckedStudent(id, op);
            PrecheckItemVO v = new PrecheckItemVO();
            v.setStudentId(s.getId());
            v.setName(s.getName());
            v.setProject(s.getProject());
            v.setLessonCount(s.getLessonCount());
            v.setTodayCount(consumptionMapper.countBetweenForStudent(
                    s.getId(), AlertUtil.todayStart(), AlertUtil.tomorrowStart()));
            v.setPointReward(pointService.dailyRewardPreview(s));
            v.setSufficient(s.getLessonCount() != null && s.getLessonCount() > 0);
            AlertUtil.Alerts a = AlertUtil.of(s.getLessonCount(), s.getExpireDate(), low, near);
            v.setLowLesson(a.lowLesson);
            v.setNearExpire(a.nearExpire);
            v.setExpired(a.expired);
            items.add(v);
        }
        return items;
    }

    // ==================== 批量消课 ====================

    /**
     * 批量消课：每名学员一次性消 1 节课。
     * 事务原子性：任一学员课时不足 → 整批失败回滚，明确提示不足者名单（单机版语义）。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<ConsumeResultVO> consumeBatch(BatchConsumeDTO dto, LoginUser op) {
        List<Long> ids = dto.getStudentIds();
        if (ids == null || ids.isEmpty()) {
            throw BusinessException.bad("未选择任何学员");
        }
        // 幂等：同一批次内的重复 ID 去重
        List<Long> distinct = ids.stream().distinct().sorted().toList();

        // 第一遍：锁行校验，收集课时不足名单（整批预检后统一报错，提示更清晰）
        List<Student> locked = new ArrayList<>(distinct.size());
        List<String> insufficient = new ArrayList<>();
        for (Long id : distinct) {
            Student s = studentMapper.selectByIdForUpdate(id);
            if (s == null || s.getIsArchived() == 1) {
                throw BusinessException.bad("学员不存在或已归档（ID=" + id + "）");
            }
            locked.add(s);
            if (s.getLessonCount() <= 0) {
                insufficient.add(s.getName());
            }
        }
        if (!insufficient.isEmpty()) {
            throw BusinessException.bad("学员「" + String.join("、", insufficient)
                    + "」剩余课时不足，请先续费或取消勾选");
        }

        // 第二遍：逐人扣减 + 写消课记录（同一事务）
        List<ConsumeResultVO> results = new ArrayList<>(locked.size());
        for (Student s : locked) {
            int before = s.getLessonCount();
            int rows = studentMapper.decrementLesson(s.getId());
            if (rows != 1) {
                // 行锁下仍失败视为并发异常，整体回滚
                throw BusinessException.bad("学员「" + s.getName() + "」课时扣减失败，本次操作已回滚");
            }
            ConsumptionRecord r = new ConsumptionRecord();
            r.setStudentId(s.getId());
            // 任课教练：教练发起时为其本人；管理侧发起时留空
            r.setCoachId(RoleConst.COACH.equals(op.getRole()) ? op.getCoachId() : null);
            r.setBeforeCount(before);
            r.setAfterCount(before - 1);
            r.setLessonType(s.getLessonType());
            r.setProject(s.getProject());
            r.setOperatorId(op.getId());
            r.setSource("BATCH");
            consumptionMapper.insert(r);
            // 每日上课积分与消课同一事务：每自然日首次消课 +300，当天再次消课不重复（PRD 4.13 规则 2）。
            // 此时已持有学员行锁，满足发放入口的前置条件（PRD 6.5.7）；整批回滚时积分一并回滚。
            int points = pointService.awardDaily(s, r.getId(), op);

            ConsumeResultVO vo = new ConsumeResultVO();
            vo.setStudentId(s.getId());
            vo.setName(s.getName());
            vo.setBefore(before);
            vo.setAfter(before - 1);
            vo.setPointDelta(points);
            results.add(vo);
        }

        logService.record(op, "CONSUME_BATCH", locked.size() + " 名学员",
                "批量消课 " + locked.size() + " 节（" + names(locked) + "）");
        return results;
    }

    // ==================== 记录查询（FR-09） ====================

    /** 分页查询：教练限定所带学员；学员限定本人 */
    public PageResult<ConsumptionVO> page(RecordQueryDTO q, LoginUser op) {
        applyScope(q, op);
        normalizeTimeRange(q);
        com.baomidou.mybatisplus.core.metadata.IPage<ConsumptionVO> page = consumptionMapper.pageQuery(
                Page.of(q.safePageNum(), q.safePageSize()), q);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /** 导出用：不分页全量（同查询条件） */
    public List<ConsumptionVO> listForExport(RecordQueryDTO q, LoginUser op) {
        applyScope(q, op);
        normalizeTimeRange(q);
        return consumptionMapper.listQuery(q);
    }

    /** 今日已消课人次（教练视角=本人所带；管理侧=全馆） */
    public long todayCount(LoginUser op) {
        RecordQueryDTO q = new RecordQueryDTO();
        applyScope(q, op);
        if (q.getScopeCoachId() != null || q.getStudentId() != null) {
            return consumptionMapper.listQuery(q).size();
        }
        return consumptionMapper.countBetween(AlertUtil.todayStart(), AlertUtil.tomorrowStart());
    }

    private void applyScope(RecordQueryDTO q, LoginUser op) {
        switch (op.getRole()) {
            case RoleConst.COACH -> q.setScopeCoachId(op.getCoachId());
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

    /** 数据范围校验：教练仅所带学员，学员仅本人，管理侧放行 */
    public Student scopeCheckedStudent(Long id, LoginUser op) {
        Student s = studentMapper.selectById(id);
        if (s == null || s.getIsArchived() == 1) {
            throw BusinessException.forbidden("学员不存在或已归档");
        }
        switch (op.getRole()) {
            case RoleConst.COACH -> {
                if (!Objects.equals(op.getCoachId(), s.getCoachId())) {
                    throw BusinessException.forbidden("该学员不由您负责");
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

    private String names(List<Student> students) {
        StringBuilder sb = new StringBuilder();
        for (Student s : students) {
            if (sb.length() > 0) sb.append("、");
            sb.append(s.getName());
        }
        return sb.toString();
    }
}
