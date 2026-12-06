package com.gym.lesson.service;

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
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.PointLogVO;
import com.gym.lesson.vo.PointResultVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 积分（PRD FR-15）：每日上课积分随消课自动发放、手工增加、流水查询。
 * 余额变动一律写 point_log（只追加），且在学员行锁内进行，与消课/续费同一并发模型。
 */
@Service
@RequiredArgsConstructor
public class PointService {

    /** 每日上课积分额度：每名学员每自然日首次消课 +300（PRD 4.13 规则 2，固定值） */
    public static final int DAILY_REWARD = 300;
    /** 单次手工增加上限（防手滑） */
    public static final int MANUAL_MAX = 100000;

    private final StudentMapper studentMapper;
    private final PointLogMapper pointLogMapper;
    private final StudentService studentService;
    private final OperationLogService logService;

    /**
     * 每日上课积分。必须在调用方事务内、已对 locked 行加锁（SELECT ... FOR UPDATE）之后调用：
     * 同一学员的并发消课被行锁串行化，「今日是否已发放」取自已加锁行上的发放日（当前读），
     * 不受可重复读旧快照影响；point_log(student_id, reward_date) 唯一索引在数据库层兜底（PRD 6.5.7）。
     *
     * @param consumeRecordId 本次消课记录 ID（流水回溯用）
     * @return 本次发放的积分；0 表示今日已发放过
     */
    public int awardDaily(Student locked, Long consumeRecordId, LoginUser op) {
        LocalDate today = LocalDate.now();
        if (alreadyRewardedToday(locked, today)) {
            return 0;
        }
        int before = balance(locked);
        if (studentMapper.awardDailyPoints(locked.getId(), DAILY_REWARD, today) != 1) {
            throw new IllegalStateException("每日上课积分发放失败，学员ID=" + locked.getId());
        }
        PointLog l = newLog(locked, DAILY_REWARD, before, PointLog.TYPE_DAILY_REWARD, "", op.getId());
        l.setRecordId(consumeRecordId);
        l.setRewardDate(today);
        pointLogMapper.insert(l);
        // 回写内存快照：同一批次内的后续逻辑读到的是最新余额
        locked.setPointCount(before + DAILY_REWARD);
        locked.setLastPointRewardDate(today);
        return DAILY_REWARD;
    }

    /** 预检提示用：本次消课可获得的每日上课积分（0 = 今日已发放）。非锁定读，不用于发放判定 */
    public int dailyRewardPreview(Student s) {
        return alreadyRewardedToday(s, LocalDate.now()) ? 0 : DAILY_REWARD;
    }

    /**
     * 手工增加积分（教练仅所带学员 / 分馆长 / 超管）：余额累加 + 流水 + 操作日志，同一事务。
     * 本期只增不减（PRD 4.13 规则 3）。
     */
    @Transactional(rollbackFor = Exception.class)
    public PointResultVO addManual(LoginUser op, Long studentId, PointAddDTO dto) {
        // Controller @Valid 之外的服务端兜底
        if (dto.getPoints() == null || dto.getPoints() <= 0 || dto.getPoints() > MANUAL_MAX) {
            throw BusinessException.bad("增加的积分数量须为 1–" + MANUAL_MAX + " 的整数");
        }
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员不能修改积分");
        }
        // 存在 + 未归档 + 数据范围（教练仅所带学员，越权 403）
        Student s = studentService.scopeChecked(studentId, op);
        Student locked = studentMapper.selectByIdForUpdate(studentId);
        int before = balance(locked);
        if (studentMapper.addPointCount(studentId, dto.getPoints()) != 1) {
            throw new IllegalStateException("积分增加失败，学员ID=" + studentId);
        }
        String remark = dto.getRemark() == null ? "" : dto.getRemark().trim();
        pointLogMapper.insert(newLog(locked, dto.getPoints(), before, PointLog.TYPE_MANUAL, remark, op.getId()));
        logService.record(op, "POINT_ADD", s.getName(), "增加积分 +" + dto.getPoints()
                + "（" + before + "→" + (before + dto.getPoints()) + "）"
                + (remark.isEmpty() ? "" : "，备注：" + remark));

        PointResultVO vo = new PointResultVO();
        vo.setStudentId(studentId);
        vo.setName(s.getName());
        vo.setBefore(before);
        vo.setAfter(before + dto.getPoints());
        vo.setDelta(dto.getPoints());
        return vo;
    }

    /** 积分流水（倒序分页）：学员仅本人、教练仅所带学员，越权 403 */
    public PageResult<PointLogVO> pageLogs(Long studentId, PageParam q, LoginUser op) {
        studentService.scopeChecked(studentId, op);
        IPage<PointLogVO> page = pointLogMapper.pageQuery(
                Page.of(q.safePageNum(), q.safePageSize()), studentId);
        return PageResult.of(page.getTotal(), page.getRecords());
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
        return l;
    }
}
