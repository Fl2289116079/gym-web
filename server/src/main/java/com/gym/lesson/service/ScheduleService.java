package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.ScheduleUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.CourseSchedule;
import com.gym.lesson.entity.CourseScheduleStudent;
import com.gym.lesson.entity.DictItem;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.CourseScheduleMapper;
import com.gym.lesson.mapper.CourseScheduleStudentMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.DashboardVO;
import com.gym.lesson.vo.MeCourseVO;
import com.gym.lesson.vo.ScheduleVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 排课（PRD 4.14 FR-16）：为某教练的某天排一节课（课程类型、时间、上课学员），
 * 是教练工作台「今日/明日上课提醒」的数据来源。
 * 数据范围：教练只看、只排自己的课，学员也只能选自己所带的；分馆长/超管可给任意在职教练排课。
 */
@Service
@RequiredArgsConstructor
public class ScheduleService {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    /** 每周重复的上限：防止误填一个很远的日期一次生成过多课表 */
    private static final int MAX_OCCURRENCES = 105;

    private final CourseScheduleMapper scheduleMapper;
    private final CourseScheduleStudentMapper scheduleStudentMapper;
    private final StudentMapper studentMapper;
    private final CoachMapper coachMapper;
    private final DictService dictService;
    private final OperationLogService logService;
    private final StudentCoachService studentCoachService;
    private final ConfigService configService;

    /** 某天课表：教练只看本人；管理侧看全馆，可按 coachId 只看某位教练 */
    public List<ScheduleVO> listOfDay(LocalDate date, Long coachId, LoginUser op) {
        assertStaff(op);
        Long scope = RoleConst.COACH.equals(op.getRole())
                ? requireCoachProfile(op)
                : coachId;
        List<CourseSchedule> list = scheduleMapper.selectList(new LambdaQueryWrapper<CourseSchedule>()
                .eq(CourseSchedule::getLessonDate, date)
                .eq(scope != null, CourseSchedule::getCoachId, scope)
                .orderByAsc(CourseSchedule::getStartTime)
                .orderByAsc(CourseSchedule::getId));
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, List<Long>> studentsBySchedule = new HashMap<>();
        for (CourseScheduleStudent cs : scheduleStudentMapper.selectList(
                new LambdaQueryWrapper<CourseScheduleStudent>()
                        .in(CourseScheduleStudent::getScheduleId,
                                list.stream().map(CourseSchedule::getId).toList()))) {
            studentsBySchedule.computeIfAbsent(cs.getScheduleId(), k -> new ArrayList<>()).add(cs.getStudentId());
        }
        Map<Long, String> studentNames = namesOf(studentsBySchedule.values().stream()
                .flatMap(List::stream).distinct().toList());
        Map<Long, String> coachNames = coachNames(list.stream().map(CourseSchedule::getCoachId).distinct().toList());

        return list.stream().map(c -> {
            ScheduleVO v = new ScheduleVO();
            v.setScheduleId(c.getId());
            v.setCoachId(c.getCoachId());
            v.setCoachName(coachNames.get(c.getCoachId()));
            v.setProject(c.getProject());
            v.setLessonDate(c.getLessonDate().toString());
            v.setStartTime(c.getStartTime() == null ? null : c.getStartTime().format(HM));
            v.setEndTime(c.getEndTime() == null ? null : c.getEndTime().format(HM));
            List<Long> ids = studentsBySchedule.getOrDefault(c.getId(), List.of());
            v.setStudentCount(ids.size());
            v.setStudents(ids.stream().map(id -> {
                ScheduleVO.StudentRef ref = new ScheduleVO.StudentRef();
                ref.setStudentId(id);
                ref.setName(studentNames.getOrDefault(id, ""));
                return ref;
            }).toList());
            return v;
        }).toList();
    }

    /**
     * 新增排课，返回生成的节数（选了「每周重复至」时会生成多节）。
     * 教练只能给自己排、只能选自己所带的学员；管理侧须指定教练，可选任意在册学员。
     */
    @Transactional(rollbackFor = Exception.class)
    public int create(LoginUser op, ScheduleUpsertDTO dto) {
        assertStaff(op);
        if (dto.getDate() == null) {
            throw BusinessException.bad("请选择上课日期");
        }
        LocalTime start = parseTime(dto.getStartTime(), "开始时间");
        LocalTime end = null;
        if (dto.getEndTime() != null && !dto.getEndTime().isBlank()) {
            end = parseTime(dto.getEndTime(), "结束时间");
            if (!end.isAfter(start)) {
                throw BusinessException.bad("结束时间须晚于开始时间");
            }
        }
        if (dto.getProject() == null || dto.getProject().isBlank()) {
            throw BusinessException.bad("请选择课程类型");
        }
        dictService.assertValid(DictItem.TYPE_PROJECT, dto.getProject());

        // 上课教练：教练本人固定为自己；管理侧必须指定且在职
        Long coachId = RoleConst.COACH.equals(op.getRole())
                ? requireCoachProfile(op)
                : dto.getCoachId();
        if (coachId == null) {
            throw BusinessException.bad("请选择上课教练");
        }
        Coach coach = coachMapper.selectById(coachId);
        if (coach == null || coach.getStatus() == null || coach.getStatus() != 1) {
            throw BusinessException.bad("上课教练不存在或已停用");
        }

        // 上课学员：去重；必须存在且未归档；教练只能排自己所带的学员
        List<Long> studentIds = dto.getStudentIds() == null ? List.of()
                : dto.getStudentIds().stream().filter(Objects::nonNull).distinct().toList();
        if (studentIds.isEmpty()) {
            throw BusinessException.bad("请选择上课学员");
        }
        List<Student> students = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                .in(Student::getId, studentIds)
                .eq(Student::getIsArchived, 0));
        if (students.size() != new HashSet<>(studentIds).size()) {
            throw BusinessException.bad("有学员不存在或已归档，请重新选择");
        }
        if (RoleConst.COACH.equals(op.getRole())
                && students.stream().anyMatch(s -> !studentCoachService.isCoachOf(coachId, s))) {
            throw BusinessException.forbidden("只能选择自己所带的学员");
        }

        // 上课日期序列：单节，或从上课日期起每周同一时间直到 repeatUntil（含）
        List<LocalDate> dates = new ArrayList<>();
        if (dto.getRepeatUntil() == null) {
            dates.add(dto.getDate());
        } else {
            if (dto.getRepeatUntil().isBefore(dto.getDate())) {
                throw BusinessException.bad("「重复至」日期不能早于上课日期");
            }
            for (LocalDate d = dto.getDate(); !d.isAfter(dto.getRepeatUntil()); d = d.plusWeeks(1)) {
                dates.add(d);
                if (dates.size() >= MAX_OCCURRENCES) {
                    throw BusinessException.bad("重复日期范围过大，最多一次排 " + MAX_OCCURRENCES + " 周");
                }
            }
        }

        for (LocalDate d : dates) {
            CourseSchedule c = new CourseSchedule();
            c.setBranchId(1L);
            c.setCoachId(coachId);
            c.setProject(dto.getProject());
            c.setLessonDate(d);
            c.setStartTime(start);
            c.setEndTime(end);
            c.setOperatorId(op.getId());
            scheduleMapper.insert(c);
            for (Long sid : studentIds) {
                CourseScheduleStudent cs = new CourseScheduleStudent();
                cs.setScheduleId(c.getId());
                cs.setStudentId(sid);
                scheduleStudentMapper.insert(cs);
            }
        }
        String names = students.stream().map(Student::getName).collect(Collectors.joining("、"));
        logService.record(op, "SCHEDULE_CREATE", dto.getProject(),
                "排课：" + dto.getProject() + " " + dto.getDate() + " " + start.format(HM)
                        + (end == null ? "" : "-" + end.format(HM)) + "，教练 " + coach.getName()
                        + "，" + students.size() + " 名学员（" + names + "）"
                        + (dates.size() > 1 ? "；每周重复至 " + dto.getRepeatUntil() + "，共 " + dates.size() + " 节" : ""));
        return dates.size();
    }

    /** 取消一节课（连同该节课的学员名单）；教练只能取消自己的课 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(LoginUser op, Long id) {
        assertStaff(op);
        CourseSchedule c = scheduleMapper.selectById(id);
        if (c == null) {
            throw BusinessException.bad("该节课不存在或已取消");
        }
        if (RoleConst.COACH.equals(op.getRole()) && !Objects.equals(c.getCoachId(), requireCoachProfile(op))) {
            throw BusinessException.forbidden("只能取消自己排的课");
        }
        scheduleMapper.deleteById(id);
        scheduleStudentMapper.delete(new LambdaQueryWrapper<CourseScheduleStudent>()
                .eq(CourseScheduleStudent::getScheduleId, id));
        logService.record(op, "SCHEDULE_CANCEL", c.getProject(),
                "取消排课：" + c.getProject() + " " + c.getLessonDate() + " " + c.getStartTime().format(HM));
    }

    /** 某教练某天的课程摘要（教练工作台「今日/明日上课提醒」用） */
    public List<DashboardVO.ScheduleBrief> briefsOf(Long coachId, LocalDate date) {
        if (coachId == null) {
            return List.of();
        }
        List<CourseSchedule> list = scheduleMapper.selectList(new LambdaQueryWrapper<CourseSchedule>()
                .eq(CourseSchedule::getCoachId, coachId)
                .eq(CourseSchedule::getLessonDate, date)
                .orderByAsc(CourseSchedule::getStartTime)
                .orderByAsc(CourseSchedule::getId));
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> counts = scheduleStudentMapper.selectList(new LambdaQueryWrapper<CourseScheduleStudent>()
                        .in(CourseScheduleStudent::getScheduleId, list.stream().map(CourseSchedule::getId).toList()))
                .stream().collect(Collectors.groupingBy(CourseScheduleStudent::getScheduleId, Collectors.counting()));
        return list.stream().map(c -> {
            DashboardVO.ScheduleBrief b = new DashboardVO.ScheduleBrief();
            b.setScheduleId(c.getId());
            b.setProject(c.getProject());
            b.setDate(c.getLessonDate().toString());
            b.setStartTime(c.getStartTime() == null ? null : c.getStartTime().format(HM));
            b.setEndTime(c.getEndTime() == null ? null : c.getEndTime().format(HM));
            b.setStudentCount(counts.getOrDefault(c.getId(), 0L).intValue());
            return b;
        }).toList();
    }

    // ==================== 内部工具 ====================

    /**
     * 学员端「课程内容」（v1.4.0，PRD 4.11）：该学员从今天起 days 天内的排课，按日期、开始时间升序。
     * 每节课带上「本次课程奖励」——每日首次签到消课的积分额度取当前配置（v1.4.0 可自定义）。
     */
    public List<MeCourseVO> upcomingOfStudent(Student student, int days) {
        LocalDate today = LocalDate.now();
        List<CourseSchedule> list = scheduleMapper.selectList(new LambdaQueryWrapper<CourseSchedule>()
                .ge(CourseSchedule::getLessonDate, today)
                .le(CourseSchedule::getLessonDate, today.plusDays(days - 1L))
                .orderByAsc(CourseSchedule::getLessonDate)
                .orderByAsc(CourseSchedule::getStartTime)
                .orderByAsc(CourseSchedule::getId));
        if (list.isEmpty()) {
            return List.of();
        }
        Set<Long> mine = scheduleStudentMapper.selectList(new LambdaQueryWrapper<CourseScheduleStudent>()
                        .eq(CourseScheduleStudent::getStudentId, student.getId())
                        .in(CourseScheduleStudent::getScheduleId,
                                list.stream().map(CourseSchedule::getId).toList()))
                .stream().map(CourseScheduleStudent::getScheduleId).collect(Collectors.toSet());
        Map<Long, String> coachNames = coachNames(list.stream().map(CourseSchedule::getCoachId).distinct().toList());
        int reward = Math.max(configService.dailyPointReward(), 0);
        // 发放日重新读库：调用方手里的 Student 可能是签到消课之前取的旧对象
        Student fresh = studentMapper.selectById(student.getId());
        boolean rewardedToday = fresh != null && today.equals(fresh.getLastPointRewardDate());

        return list.stream().filter(c -> mine.contains(c.getId())).map(c -> {
            MeCourseVO v = new MeCourseVO();
            v.setScheduleId(c.getId());
            v.setDate(c.getLessonDate().toString());
            v.setStartTime(c.getStartTime() == null ? null : c.getStartTime().format(HM));
            v.setEndTime(c.getEndTime() == null ? null : c.getEndTime().format(HM));
            v.setProject(c.getProject());
            v.setCoachName(coachNames.get(c.getCoachId()));
            v.setReward(reward);
            v.setRewardedToday(rewardedToday);
            return v;
        }).toList();
    }

    private void assertStaff(LoginUser op) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员不能使用排课功能");
        }
    }

    private Long requireCoachProfile(LoginUser op) {
        if (op.getCoachId() == null) {
            throw BusinessException.forbidden("当前账号未关联教练档案，请联系分馆长");
        }
        return op.getCoachId();
    }

    private LocalTime parseTime(String text, String label) {
        if (text == null || text.isBlank()) {
            throw BusinessException.bad("请选择" + label);
        }
        try {
            return LocalTime.parse(text.trim(), HM);
        } catch (Exception e) {
            throw BusinessException.bad(label + "格式应为 HH:mm");
        }
    }

    private Map<Long, String> namesOf(List<Long> studentIds) {
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        return studentMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(Student::getId, Student::getName, (a, b) -> a));
    }

    private Map<Long, String> coachNames(List<Long> coachIds) {
        if (coachIds.isEmpty()) {
            return Map.of();
        }
        return coachMapper.selectBatchIds(coachIds).stream()
                .collect(Collectors.toMap(Coach::getId, Coach::getName, (a, b) -> a));
    }
}
