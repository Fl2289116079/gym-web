package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.CoachUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.CoachVO;
import com.gym.lesson.vo.StudentVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 教练与员工管理（PRD FR-04）：创建教练档案并自动开通教练账号；学员指派。
 */
@Service
@RequiredArgsConstructor
public class CoachService {

    private final CoachMapper coachMapper;
    private final SysUserMapper userMapper;
    private final StudentMapper studentMapper;
    private final SysUserService userService;
    private final OperationLogService logService;
    private final StudentService studentService;

    /** 教练列表（含账号状态与名下学员数） */
    public List<CoachVO> list(LoginUser op) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可查看教练管理");
        }
        List<Coach> coaches = coachMapper.selectList(new LambdaQueryWrapper<Coach>()
                .orderByAsc(Coach::getStatus).orderByDesc(Coach::getId));
        if (coaches.isEmpty()) return List.of();

        // 一次性取关联账号与学员数
        Map<Long, SysUser> accountByCoach = userMapper.selectList(
                        new LambdaQueryWrapper<SysUser>().eq(SysUser::getRole, RoleConst.COACH))
                .stream().filter(u -> u.getCoachId() != null)
                .collect(java.util.stream.Collectors.toMap(SysUser::getCoachId, u -> u, (a, b) -> a));
        Map<Long, Long> studentCountByCoach = studentMapper.selectList(
                        new LambdaQueryWrapper<Student>().eq(Student::getIsArchived, 0))
                .stream().filter(s -> s.getCoachId() != null)
                .collect(java.util.stream.Collectors.groupingBy(Student::getCoachId, java.util.stream.Collectors.counting()));

        return coaches.stream().map(c -> {
            CoachVO v = new CoachVO();
            v.setId(c.getId());
            v.setName(c.getName());
            v.setPhone(c.getPhone());
            v.setRemark(c.getRemark());
            v.setStatus(c.getStatus());
            v.setStudentCount(studentCountByCoach.getOrDefault(c.getId(), 0L).intValue());
            v.setCreatedAt(c.getCreatedAt() == null ? null : c.getCreatedAt().toString());
            SysUser account = accountByCoach.get(c.getId());
            if (account != null) {
                v.setAccountId(account.getId());
                v.setAccountUsername(account.getUsername());
                v.setAccountStatus(account.getStatus());
            }
            return v;
        }).toList();
    }

    /** 新建教练：档案 + 教练账号（初始密码仅返回一次） */
    @Transactional(rollbackFor = Exception.class)
    public String create(LoginUser op, CoachUpsertDTO dto) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可创建教练");
        }
        Coach c = new Coach();
        c.setBranchId(1L);
        c.setName(dto.getName().trim());
        c.setPhone(dto.getPhone().trim());
        c.setRemark(dto.getRemark());
        c.setStatus(1);
        coachMapper.insert(c);
        String pwd = userService.createCoachAccount(op, dto.getPhone().trim(), dto.getName().trim(), c.getId(),
                dto.getInitialPassword());
        logService.record(op, "COACH_CREATE", c.getName(),
                "新建教练 " + c.getName() + "（登录手机号 " + c.getPhone() + "）");
        return pwd;
    }

    /** 编辑教练档案/状态；停用联动停用账号并提示学员改派 */
    @Transactional(rollbackFor = Exception.class)
    public void update(LoginUser op, Long id, CoachUpsertDTO dto, Integer status) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可编辑教练");
        }
        Coach c = coachMapper.selectById(id);
        if (c == null) {
            throw BusinessException.bad("教练不存在");
        }
        Coach patch = new Coach();
        patch.setId(id);
        if (dto != null) {
            if (dto.getName() != null && !dto.getName().isBlank()) patch.setName(dto.getName().trim());
            if (dto.getPhone() != null && !dto.getPhone().isBlank()) patch.setPhone(dto.getPhone().trim());
            if (dto.getRemark() != null) patch.setRemark(dto.getRemark());
        }
        if (status != null) patch.setStatus(status);
        coachMapper.updateById(patch);

        if (status != null) {
            SysUser account = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getCoachId, id).eq(SysUser::getRole, RoleConst.COACH));
            if (account != null) {
                userService.setAccountStatus(op, account, status);
            }
            if (status == 0) {
                logService.record(op, "COACH_DISABLE", c.getName(),
                        "停用教练 " + c.getName() + "（账号同步停用，名下学员需改派）");
                return;
            }
        }
        logService.record(op, "COACH_UPDATE", c.getName(), "编辑教练档案：" + c.getName());
    }

    /** 教练名下学员（管理侧或教练本人） */
    public List<StudentVO> studentsOfCoach(Long coachId, LoginUser op) {
        boolean self = RoleConst.COACH.equals(op.getRole())
                && Objects.equals(op.getCoachId(), coachId);
        if (!RoleConst.isManager(op.getRole()) && !self) {
            throw BusinessException.forbidden("仅可查看本人学员");
        }
        List<Student> students = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                .eq(Student::getCoachId, coachId)
                .eq(Student::getIsArchived, 0)
                .orderByAsc(Student::getExpireDate).orderByAsc(Student::getName));
        return studentService.toVOs(students);
    }
}
