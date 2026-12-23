package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.dto.PointAddDTO;
import com.gym.lesson.entity.PointLog;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.PointLogMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.PointLogVO;
import com.gym.lesson.vo.PointResultVO;
import com.gym.lesson.vo.PointStudentVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 积分（PRD FR-15）：每日上课积分随消课自动发放、手工增加/扣减、流水查询、积分栏目。
 * 余额变动一律写 point_log（只追加），且在学员行锁内进行，与消课/续费同一并发模型。
 */
@Service
@RequiredArgsConstructor
public class PointService {

    /**
     * 每日上课积分的默认额度（PRD 4.13 规则 2）。v1.4.0 起实际额度可在「阈值配置」里自定义，
     * 发放与预检一律读 configService.dailyPointReward()，这个常量只在配置缺失时兜底。
     */
    public static final int DAILY_REWARD = ConfigService.DEFAULT_DAILY_POINT_REWARD;
    /** 单次手工调整上限（防手滑） */
    public static final int MANUAL_MAX = 100000;

    /** 学员列表按姓名排序用的中文排序器（拼音序；数据库的 general_ci 对中文按码位排，看起来是乱的） */
    private static final Collator NAME_COLLATOR = Collator.getInstance(Locale.CHINA);

    private final StudentMapper studentMapper;
    private final PointLogMapper pointLogMapper;
    private final StudentService studentService;
    private final OperationLogService logService;
    private final ConfigService configService;
    private final StudentCoachService studentCoachService;

    /**
     * 每日上课积分。必须在调用方事务内、已对 locked 行加锁（SELECT ... FOR UPDATE）之后调用：
     * 同一学员的并发消课被行锁串行化，「今日是否已发放」取自已加锁行上的发放日（当前读），
     * 不受可重复读旧快照影响；point_log(student_id, reward_date) 唯一索引在数据库层兜底（PRD 6.5.7）。
     *
     * @param consumeRecordId 本次消课记录 ID（流水回溯用）
     * @return 本次发放的积分；0 表示今日已发放过
     */
    public int awardDaily(Student locked, Long consumeRecordId, LoginUser op) {
        return awardDaily(locked, consumeRecordId, LocalDate.now(), op);
    }

    /**
     * 按指定的上课日期发放（v1.5.0：下课后自动签到用，服务停机后补跑时上课日期可能早于今天）。
     * 发放日只往前走：更晚的一天已经发过时就不再发——否则补跑历史课次会把发放日记回早的一天，今天就能再领一次。
     *
     * @param op 操作人；系统自动发放传 null
     */
    public int awardDaily(Student locked, Long consumeRecordId, LocalDate rewardDate, LoginUser op) {
        LocalDate last = locked.getLastPointRewardDate();
        if (last != null && !last.isBefore(rewardDate)) {
            return 0;
        }
        // 额度取当前配置（v1.4.0 可自定义）；配置为 0 时不发，也不登记发放日
        int reward = configService.dailyPointReward();
        if (reward <= 0) {
            return 0;
        }
        int before = balance(locked);
        if (studentMapper.awardDailyPoints(locked.getId(), reward, rewardDate) != 1) {
            throw new IllegalStateException("每日上课积分发放失败，学员ID=" + locked.getId());
        }
        PointLog l = newLog(locked, reward, before, PointLog.TYPE_DAILY_REWARD, "", op == null ? null : op.getId());
        l.setRecordId(consumeRecordId);
        l.setRewardDate(rewardDate);
        pointLogMapper.insert(l);
        // 回写内存快照：同一批次内的后续逻辑读到的是最新余额
        locked.setPointCount(before + reward);
        locked.setLastPointRewardDate(rewardDate);
        return reward;
    }

    /** 预检提示用：本次消课可获得的每日上课积分（0 = 今日已发放或额度配置为 0）。非锁定读，不用于发放判定 */
    public int dailyRewardPreview(Student s) {
        return alreadyRewardedToday(s, LocalDate.now()) ? 0 : Math.max(configService.dailyPointReward(), 0);
    }

    /**
     * 补记请假时扣回某次消课发放的每日上课积分（v1.7.0：教练课后补请假，发的积分要收回去）。
     * 按消课记录找到当日那笔发放流水；余额不足时只扣回剩余部分（学员可能已经把积分用掉），流水如实记录。
     * 须在调用方事务内、已对 locked 行加锁之后调用（与发放同一并发模型）。
     *
     * @return 实际扣回的积分数（0 = 这次消课没有发过积分）
     */
    public int reverseDailyAward(Student locked, Long consumptionRecordId, LoginUser op) {
        return reverseDailyAward(locked, consumptionRecordId, op, "补记请假，退回上课积分");
    }

    /**
     * 同 {@link #reverseDailyAward(Student, Long, LoginUser)}，但流水备注按触发场景区分：
     * v2.2.0 起撤回手动消课也走积分退回，备注不能都写成「补记请假」。
     */
    public int reverseDailyAward(Student locked, Long consumptionRecordId, LoginUser op, String remark) {
        PointLog origin = pointLogMapper.selectOne(new LambdaQueryWrapper<PointLog>()
                .eq(PointLog::getRecordId, consumptionRecordId)
                .eq(PointLog::getType, PointLog.TYPE_DAILY_REWARD)
                .last("LIMIT 1"));
        if (origin == null || origin.getDelta() <= 0) {
            return 0;
        }
        int before = balance(locked);
        int cut = Math.min(before, origin.getDelta());
        if (cut > 0) {
            if (studentMapper.deductPointCount(locked.getId(), cut) != 1) {
                throw new IllegalStateException("扣回上课积分失败，学员ID=" + locked.getId());
            }
            PointLog l = newLog(locked, -cut, before, PointLog.TYPE_MANUAL_DEDUCT, remark, op.getId());
            l.setRecordId(consumptionRecordId);
            pointLogMapper.insert(l);
            locked.setPointCount(before - cut);
        }
        return cut;
    }

    /**
     * 手工增加积分（教练仅所带学员 / 分馆长 / 超管）：余额累加 + 流水 + 操作日志，同一事务。
     */
    @Transactional(rollbackFor = Exception.class)
    public PointResultVO addManual(LoginUser op, Long studentId, PointAddDTO dto) {
        assertPoints(dto);
        assertNotStudent(op);
        // 存在 + 未归档 + 数据范围（教练仅所带学员，越权 403）
        Student s = studentService.scopeChecked(studentId, op);
        Student locked = studentMapper.selectByIdForUpdate(studentId);
        int before = balance(locked);
        if (studentMapper.addPointCount(studentId, dto.getPoints()) != 1) {
            throw new IllegalStateException("积分增加失败，学员ID=" + studentId);
        }
        String remark = remarkOf(dto);
        pointLogMapper.insert(newLog(locked, dto.getPoints(), before, PointLog.TYPE_MANUAL, remark, op.getId()));
        logService.record(op, "POINT_ADD", s.getName(), "增加积分 +" + dto.getPoints()
                + "（" + before + "→" + (before + dto.getPoints()) + "）"
                + (remark.isEmpty() ? "" : "，备注：" + remark));

        return result(studentId, s, before, dto.getPoints());
    }

    /**
     * 手工扣减积分（v1.2.0，权限同增加）：余额减去指定数量 + 流水 + 操作日志，同一事务。
     * 余额不足时拒绝，余额不会为负：行锁内先判一次，条件更新 point_count >= delta 在数据库层兜底。
     */
    @Transactional(rollbackFor = Exception.class)
    public PointResultVO deductManual(LoginUser op, Long studentId, PointAddDTO dto) {
        assertPoints(dto);
        assertNotStudent(op);
        Student s = studentService.scopeChecked(studentId, op);
        Student locked = studentMapper.selectByIdForUpdate(studentId);
        int before = balance(locked);
        if (before < dto.getPoints()) {
            throw BusinessException.bad("积分余额不足，无法扣减（当前 " + before + "）");
        }
        if (studentMapper.deductPointCount(studentId, dto.getPoints()) != 1) {
            throw BusinessException.bad("积分余额不足，无法扣减（当前 " + before + "）");
        }
        String remark = remarkOf(dto);
        pointLogMapper.insert(newLog(locked, -dto.getPoints(), before, PointLog.TYPE_MANUAL_DEDUCT, remark, op.getId()));
        logService.record(op, "POINT_DEDUCT", s.getName(), "扣减积分 -" + dto.getPoints()
                + "（" + before + "→" + (before - dto.getPoints()) + "）"
                + (remark.isEmpty() ? "" : "，备注：" + remark));

        return result(studentId, s, before, -dto.getPoints());
    }

    /** 积分栏目（v1.2.0）：在册学员按姓名排序 + 关键字检索，带积分余额。教练只看所带学员，学员 403。
     *  branchId 仅超管有效（v1.5.0：分馆长的查询已在数据层限定为本馆）；不传=超管看全部分馆 */
    public PageResult<PointStudentVO> pageStudents(String keyword, Long branchId, PageParam q, LoginUser op) {
        assertNotStudent(op);
        LambdaQueryWrapper<Student> w = new LambdaQueryWrapper<Student>().eq(Student::getIsArchived, 0);
        if (RoleConst.SUPER_ADMIN.equals(op.getRole()) && branchId != null) {
            w.eq(Student::getBranchId, branchId);
        }
        if (RoleConst.COACH.equals(op.getRole())) {
            studentCoachService.restrictToCoach(w, studentService.requireCoachProfile(op));
        }
        String kw = keyword == null ? "" : keyword.trim();
        // 学员规模是数百人：全量取出后在 Java 侧按拼音排序再分页，避免把中文排序交给数据库
        List<Student> sorted = studentMapper.selectList(w).stream()
                .filter(s -> kw.isEmpty() || s.getName().contains(kw))
                .sorted(Comparator.comparing(Student::getName, NAME_COLLATOR).thenComparing(Student::getId))
                .toList();
        int from = Math.min((q.safePageNum() - 1) * q.safePageSize(), sorted.size());
        int to = Math.min(from + q.safePageSize(), sorted.size());
        List<Student> page = sorted.subList(from, to);

        Map<Long, String> coachNames = studentCoachService.coachNames(page);
        Map<Long, List<Long>> coachIds = studentCoachService.effectiveCoachIds(page);
        List<PointStudentVO> list = page.stream().map(s -> {
            PointStudentVO v = new PointStudentVO();
            v.setStudentId(s.getId());
            v.setBranchId(s.getBranchId());
            v.setName(s.getName());
            v.setProject(s.getProject());
            v.setCoachName(coachNames.get(s.getId()));
            v.setNoCoach(coachIds.getOrDefault(s.getId(), List.of()).isEmpty());
            v.setPointCount(balance(s));
            return v;
        }).toList();
        return PageResult.of(sorted.size(), list);
    }

    /** 积分流水（倒序分页）：学员仅本人、教练仅所带学员，越权 403 */
    public PageResult<PointLogVO> pageLogs(Long studentId, PageParam q, LoginUser op) {
        studentService.scopeChecked(studentId, op);
        IPage<PointLogVO> page = pointLogMapper.pageQuery(
                Page.of(q.safePageNum(), q.safePageSize()), studentId);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    // ==================== 内部工具 ====================

    /** Controller 的 Bean Validation 之外的服务端兜底（单测与内部调用不走 Controller） */
    private void assertPoints(PointAddDTO dto) {
        if (dto.getPoints() == null || dto.getPoints() <= 0 || dto.getPoints() > MANUAL_MAX) {
            throw BusinessException.bad("调整的积分数量须为 1–" + MANUAL_MAX + " 的整数");
        }
    }

    private void assertNotStudent(LoginUser op) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员不能修改积分");
        }
    }

    private static String remarkOf(PointAddDTO dto) {
        return dto.getRemark() == null ? "" : dto.getRemark().trim();
    }

    private static PointResultVO result(Long studentId, Student s, int before, int delta) {
        PointResultVO vo = new PointResultVO();
        vo.setStudentId(studentId);
        vo.setName(s.getName());
        vo.setBefore(before);
        vo.setAfter(before + delta);
        vo.setDelta(delta);
        return vo;
    }

    private boolean alreadyRewardedToday(Student s, LocalDate today) {
        return today.equals(s.getLastPointRewardDate());
    }

    /** 存量行的余额列非空（V4 默认 0）；null 兜底只为防御测试直插数据 */
    private int balance(Student s) {
        return s.getPointCount() == null ? 0 : s.getPointCount();
    }

    private PointLog newLog(Student s, int delta, int before, String type, String remark, Long operatorId) {
        PointLog l = new PointLog();
        l.setStudentId(s.getId());
        l.setDelta(delta);
        l.setBeforeCount(before);
        l.setAfterCount(before + delta);
        l.setType(type);
        l.setRemark(remark);
        l.setOperatorId(operatorId);
        // 流水跟着学员的分馆走：超管跨馆操作时不能落到超管自己的分馆
        l.setBranchId(s.getBranchId() == null ? BranchScope.of(null) : s.getBranchId());
        return l;
    }
}
