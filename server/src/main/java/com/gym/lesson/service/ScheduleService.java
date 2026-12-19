package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.ScheduleClassDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.DictItem;
import com.gym.lesson.entity.ScheduleBooking;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleClassStudent;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.ScheduleLesson;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.ScheduleBookingMapper;
import com.gym.lesson.mapper.ScheduleClassMapper;
import com.gym.lesson.mapper.ScheduleClassStudentMapper;
import com.gym.lesson.mapper.ScheduleLeaveMapper;
import com.gym.lesson.mapper.ScheduleLessonMapper;
import com.gym.lesson.mapper.ScheduleLessonStudentMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.BookingOptionVO;
import com.gym.lesson.vo.ClassRosterVO;
import com.gym.lesson.vo.DashboardVO;
import com.gym.lesson.vo.MeCourseVO;
import com.gym.lesson.vo.ScheduleClassVO;
import com.gym.lesson.vo.StudentClassVO;
import com.gym.lesson.vo.TimetableVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 排课（v1.5.0，按 V5.0 需求文档重做，PRD 4.14 FR-16）。
 *
 * 一个「班级」= 教练 + 周几 + 上课时间 + 课程类型，每周循环上课；学员报课（加入班级）即开始上课，
 * 不设结束日期——课时消耗完后，下课后自动签到会失败并通知教练，这个班对该学员就算结束了。
 * 下课后的自动签到见 {@link ScheduleAutoSignService}，约课 / 请假 / 候补见 {@link ScheduleBookingService}。
 *
 * 数据范围：教练只看、只排自己的班，只能选自己所带的学员；分馆长 / 超管可给任意在职教练排课。
 * 分馆之间由数据层自动隔离（{@link com.gym.lesson.config.BranchLineHandler}）。
 */
@Service
@RequiredArgsConstructor
public class ScheduleService {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    /** 下标 0 = 周一 */
    public static final String[] WEEKDAY_NAMES = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    /** 待上课（课程详情里还没下课的学员） */
    public static final String STATUS_WAITING = "WAITING";
    /** 候补中 */
    public static final String STATUS_WAITING_LIST = "WAITING";

    private final ScheduleClassMapper classMapper;
    private final ScheduleClassStudentMapper classStudentMapper;
    private final ScheduleLessonMapper lessonMapper;
    private final ScheduleLessonStudentMapper lessonStudentMapper;
    private final ScheduleLeaveMapper leaveMapper;
    private final ScheduleBookingMapper bookingMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final StudentMapper studentMapper;
    private final CoachMapper coachMapper;
    private final DictService dictService;
    private final OperationLogService logService;
    private final StudentCoachService studentCoachService;
    private final ConfigService configService;

    // ==================== 通用小工具 ====================

    /** 周一=1 … 周日=7（与 LocalDate.getDayOfWeek().getValue() 一致） */
    public static int weekdayOf(LocalDate d) {
        return d.getDayOfWeek().getValue();
    }

    public static LocalDate mondayOf(LocalDate d) {
        return d.with(DayOfWeek.MONDAY);
    }

    public static String weekdayName(Integer weekday) {
        return weekday == null || weekday < 1 || weekday > 7 ? "" : WEEKDAY_NAMES[weekday - 1];
    }

    public static String hm(LocalTime t) {
        return t == null ? null : t.format(HM);
    }

    /** 一节课的叫法：周五 18:00–19:30 */
    public static String slotLabel(ScheduleClass c) {
        return weekdayName(c.getWeekday()) + " " + hm(c.getStartTime()) + "–" + hm(c.getEndTime());
    }

    /** 一节课的完整叫法：12月11日 周五 18:00–19:30 */
    public static String lessonLabel(ScheduleClass c, LocalDate d) {
        return d.getMonthValue() + "月" + d.getDayOfMonth() + "日 " + slotLabel(c);
    }

    /** 某天的这节课的开始、结束时刻 */
    public static LocalDateTime lessonStart(ScheduleClass c, LocalDate d) {
        return d.atTime(c.getStartTime());
    }

    public static LocalDateTime lessonEnd(ScheduleClass c, LocalDate d) {
        return d.atTime(c.getEndTime());
    }

    /** 班级在某天是否上课：周几对得上，且在生效范围内 */
    public static boolean occursOn(ScheduleClass c, LocalDate d) {
        if (c.getWeekday() != weekdayOf(d) || c.getValidFrom() == null || d.isBefore(c.getValidFrom())) {
            return false;
        }
        return c.getValidUntil() == null || !d.isAfter(c.getValidUntil());
    }

    // ==================== 班级维护 ====================

    @Transactional(rollbackFor = Exception.class)
    public ScheduleClassVO create(LoginUser op, ScheduleClassDTO dto) {
        assertStaff(op);
        Long coachId = RoleConst.COACH.equals(op.getRole()) ? requireCoachProfile(op) : dto.getCoachId();
        if (coachId == null) {
            throw BusinessException.bad("请选择上课教练");
        }
        Coach coach = requireCoach(coachId, true);
        Form form = validate(dto, null);
        assertSlotFree(coachId, form, null);
        List<Student> students = pickableStudents(dto.getStudentIds(), op, coachId);

        ScheduleClass c = new ScheduleClass();
        c.setBranchId(coach.getBranchId() == null ? BranchScope.of(op) : coach.getBranchId());
        c.setCoachId(coachId);
        c.setProject(form.project());
        c.setWeekday(form.weekday());
        c.setStartTime(form.start());
        c.setEndTime(form.end());
        c.setCapacity(form.capacity());
        c.setStatus(1);
        c.setValidFrom(firstValidDate(form.weekday(), form.end()));
        c.setOperatorId(op.getId());
        classMapper.insert(c);
        students.forEach(s -> enroll(c, s.getId()));
        logService.record(op, "SCHEDULE_CREATE", form.project(), "排课：" + slotLabel(c) + " " + form.project()
                + "，教练 " + coach.getName() + "，" + students.size() + " 名学员"
                + (students.isEmpty() ? "" : "（" + students.stream().map(Student::getName).collect(Collectors.joining("、")) + "）"));
        return get(op, c.getId());
    }

    /** 编辑班级：课程类型、周几、时间、教练、最高人数、启停，只传要改的字段 */
    @Transactional(rollbackFor = Exception.class)
    public ScheduleClassVO update(LoginUser op, Long id, ScheduleClassDTO dto) {
        assertStaff(op);
        ScheduleClass existing = requireClass(op, id);
        Long coachId = RoleConst.COACH.equals(op.getRole()) || dto.getCoachId() == null
                ? existing.getCoachId() : dto.getCoachId();
        Coach coach = requireCoach(coachId, true);
        Form form = validate(dto, Form.of(existing));
        assertSlotFree(coachId, form, id);
        int fixed = activeFixedIds(id).size();
        if (form.capacity() != null && form.capacity() < fixed) {
            throw BusinessException.bad("最高人数不能小于当前学员数（" + fixed + " 人）");
        }

        boolean scheduleChanged = !Objects.equals(existing.getWeekday(), form.weekday())
                || !existing.getStartTime().equals(form.start())
                || !existing.getEndTime().equals(form.end())
                || !Objects.equals(existing.getCoachId(), coachId);
        boolean disabling = Integer.valueOf(0).equals(dto.getStatus()) && !Integer.valueOf(0).equals(existing.getStatus());
        boolean enabling = Integer.valueOf(1).equals(dto.getStatus()) && Integer.valueOf(0).equals(existing.getStatus());

        LambdaUpdateWrapper<ScheduleClass> w = new LambdaUpdateWrapper<ScheduleClass>()
                .eq(ScheduleClass::getId, id)
                .set(ScheduleClass::getCoachId, coachId)
                .set(ScheduleClass::getProject, form.project())
                .set(ScheduleClass::getWeekday, form.weekday())
                .set(ScheduleClass::getStartTime, form.start())
                .set(ScheduleClass::getEndTime, form.end())
                .set(ScheduleClass::getCapacity, form.capacity());
        if (scheduleChanged) {
            // 时间或教练变了：从今天起按新安排算，不回头补之前没上的课；之后的约课作废
            w.set(ScheduleClass::getValidFrom, nextValidDate(existing.getWeekday(), form.weekday(), form.end()));
            cancelFutureBookings(id);
        }
        if (disabling) {
            w.set(ScheduleClass::getValidUntil, LocalDate.now());
            cancelFutureBookings(id);
        } else if (enabling) {
            // 重新启用后从今天起算：停用期间没上的课不补
            w.set(ScheduleClass::getValidUntil, null)
                    .set(ScheduleClass::getValidFrom, firstValidDate(form.weekday(), form.end()));
        }
        if (dto.getStatus() != null) {
            w.set(ScheduleClass::getStatus, dto.getStatus() == 1 ? 1 : 0);
        }
        classMapper.update(null, w);
        logService.record(op, "SCHEDULE_UPDATE", form.project(), "修改排课：" + slotLabel(existing) + " → "
                + weekdayName(form.weekday()) + " " + hm(form.start()) + "–" + hm(form.end()) + " " + form.project()
                + "，教练 " + coach.getName());
        return get(op, id);
    }

    /** 删除班级：班里的学员、之后的约课与请假一并清掉；已上的课次与消课记录保留 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(LoginUser op, Long id) {
        assertStaff(op);
        ScheduleClass c = requireClass(op, id);
        removeClass(c);
        logService.record(op, "SCHEDULE_CANCEL", c.getProject(), "删除班级：" + slotLabel(c) + " " + c.getProject());
    }

    /** 教练账号被删除时调用（同一事务）：删除其全部班级，返回删除的班级数 */
    public int deleteByCoach(Long coachId) {
        List<ScheduleClass> list = classMapper.selectList(new LambdaQueryWrapper<ScheduleClass>()
                .eq(ScheduleClass::getCoachId, coachId));
        list.forEach(this::removeClass);
        return list.size();
    }

    private void removeClass(ScheduleClass c) {
        cancelFutureBookings(c.getId());
        leaveMapper.delete(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getClassId, c.getId())
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)
                .ge(ScheduleLeave::getLessonDate, LocalDate.now()));
        classStudentMapper.delete(new LambdaQueryWrapper<ScheduleClassStudent>()
                .eq(ScheduleClassStudent::getClassId, c.getId()));
        classMapper.deleteById(c.getId());
    }

    /** 今天及之后还没上的约课作废（班级删了、停了、时间变了） */
    private void cancelFutureBookings(Long classId) {
        bookingMapper.update(null, new LambdaUpdateWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getToClassId, classId)
                .in(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED, ScheduleBooking.STATUS_WAITING)
                .ge(ScheduleBooking::getLessonDate, LocalDate.now())
                .set(ScheduleBooking::getStatus, ScheduleBooking.STATUS_CANCELLED));
    }

    /** 给班级加固定学员 */
    @Transactional(rollbackFor = Exception.class)
    public ScheduleClassVO addStudents(LoginUser op, Long classId, List<Long> studentIds) {
        assertStaff(op);
        ScheduleClass c = requireClass(op, classId);
        List<Student> students = pickableStudents(studentIds, op, c.getCoachId());
        Set<Long> current = memberIds(classId);
        List<Student> adding = students.stream().filter(s -> !current.contains(s.getId())).toList();
        assertSeats(c, classId, adding.size());
        adding.forEach(s -> enroll(c, s.getId()));
        if (!adding.isEmpty()) {
            logService.record(op, "SCHEDULE_STUDENT_ADD", c.getProject(), "班级 " + slotLabel(c) + " " + c.getProject()
                    + " 加入学员：" + adding.stream().map(Student::getName).collect(Collectors.joining("、")));
        }
        return get(op, classId);
    }

    /** 把学员移出班级；之后还没上的请假一并撤销 */
    @Transactional(rollbackFor = Exception.class)
    public void removeStudent(LoginUser op, Long classId, Long studentId) {
        assertStaff(op);
        ScheduleClass c = requireClass(op, classId);
        dropStudent(classId, studentId);
        logService.record(op, "SCHEDULE_STUDENT_REMOVE", c.getProject(),
                "班级 " + slotLabel(c) + " " + c.getProject() + " 移出学员 ID=" + studentId);
    }

    /**
     * 覆盖式设置学员的固定班级（新增 / 编辑学员表单的「课程时间」、学员详情里改课）：
     * 加入新选的班、退出没选的班。教练只能给自己所带的学员选自己教的班。
     */
    @Transactional(rollbackFor = Exception.class)
    public void replaceStudentClasses(LoginUser op, Long studentId, List<Long> classIds) {
        List<Long> target = classIds == null ? List.of()
                : classIds.stream().filter(Objects::nonNull).distinct().toList();
        Set<Long> current = classStudentMapper.selectList(new LambdaQueryWrapper<ScheduleClassStudent>()
                        .eq(ScheduleClassStudent::getStudentId, studentId))
                .stream().map(ScheduleClassStudent::getClassId).collect(Collectors.toSet());
        List<Long> adding = target.stream().filter(id -> !current.contains(id)).toList();
        if (!adding.isEmpty()) {
            List<ScheduleClass> classes = classMapper.selectList(new LambdaQueryWrapper<ScheduleClass>()
                    .in(ScheduleClass::getId, adding));
            if (classes.size() != new HashSet<>(adding).size()) {
                throw BusinessException.bad("有班级不存在或不属于本馆，请重新选择");
            }
            for (ScheduleClass c : classes) {
                if (c.getStatus() == null || c.getStatus() != 1) {
                    throw BusinessException.bad("班级「" + slotLabel(c) + " " + c.getProject() + "」已停用");
                }
                if (RoleConst.COACH.equals(op.getRole()) && !Objects.equals(c.getCoachId(), requireCoachProfile(op))) {
                    throw BusinessException.forbidden("只能给学员选择自己教的班级");
                }
                assertSeats(c, c.getId(), 1);
            }
            classes.forEach(c -> enroll(c, studentId));
        }
        for (Long old : current) {
            if (!target.contains(old)) {
                dropStudent(old, studentId);
            }
        }
        logService.record(op, "STUDENT_CLASSES", String.valueOf(studentId),
                "设置学员课程时间：学员 ID=" + studentId + "，班级 " + target.size() + " 个");
    }

    private void enroll(ScheduleClass c, Long studentId) {
        ScheduleClassStudent cs = new ScheduleClassStudent();
        cs.setBranchId(c.getBranchId());
        cs.setClassId(c.getId());
        cs.setStudentId(studentId);
        classStudentMapper.insert(cs);
    }

    private void dropStudent(Long classId, Long studentId) {
        classStudentMapper.delete(new LambdaQueryWrapper<ScheduleClassStudent>()
                .eq(ScheduleClassStudent::getClassId, classId)
                .eq(ScheduleClassStudent::getStudentId, studentId));
        leaveMapper.delete(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getClassId, classId)
                .eq(ScheduleLeave::getStudentId, studentId)
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)
                .ge(ScheduleLeave::getLessonDate, LocalDate.now()));
    }

    /** 满员拦截：固定学员（在册）加上要进的人数不能超过最高人数 */
    private void assertSeats(ScheduleClass c, Long classId, int addCount) {
        if (c.getCapacity() != null && c.getCapacity() > 0 && addCount > 0) {
            int used = activeFixedIds(classId).size();
            if (used + addCount > c.getCapacity()) {
                throw BusinessException.bad("班级「" + slotLabel(c) + " " + c.getProject() + "」已满（上限 "
                        + c.getCapacity() + " 人），请先调整最高人数");
            }
        }
    }

    // ==================== 查询：班级、课表、课程详情 ====================

    public ScheduleClassVO get(LoginUser op, Long id) {
        assertStaff(op);
        return toVO(requireClass(op, id));
    }

    /** 班级下拉：新增 / 编辑学员的「课程时间」只取启用中的；排课页列出已停用的班（好恢复或删除）时带 includeDisabled。branchId 仅超管有效 */
    public List<ScheduleClassVO> options(LoginUser op, Long branchId, boolean includeDisabled) {
        assertStaff(op);
        Long coachId = RoleConst.COACH.equals(op.getRole()) ? requireCoachProfile(op) : null;
        List<ScheduleClass> list = classMapper.selectList(new LambdaQueryWrapper<ScheduleClass>()
                .eq(!includeDisabled, ScheduleClass::getStatus, 1)
                .eq(coachId != null, ScheduleClass::getCoachId, coachId)
                .eq(branchId != null && RoleConst.SUPER_ADMIN.equals(op.getRole()), ScheduleClass::getBranchId, branchId)
                .orderByAsc(ScheduleClass::getWeekday)
                .orderByAsc(ScheduleClass::getStartTime));
        Map<Long, Integer> counts = activeCountByClass(list.stream().map(ScheduleClass::getId).toList());
        Map<Long, String> coachNames = coachNames(list.stream().map(ScheduleClass::getCoachId).distinct().toList());
        return list.stream().map(c -> toVO(c, List.of(), counts.getOrDefault(c.getId(), 0), coachNames)).toList();
    }

    /** 周课表：教练固定看本人；管理侧不传 coachId 是全部教练的课程总表，传了只看该教练 */
    public TimetableVO timetable(LoginUser op, Long coachId, LocalDate date) {
        assertStaff(op);
        Long scope = RoleConst.COACH.equals(op.getRole()) ? requireCoachProfile(op) : coachId;
        LocalDate monday = mondayOf(date == null ? LocalDate.now() : date);
        List<ScheduleClass> classes = enabledClasses(scope);
        Map<Long, String> coachNames = coachNames(classes.stream().map(ScheduleClass::getCoachId).distinct().toList());
        Map<Long, Integer> counts = activeCountByClass(classes.stream().map(ScheduleClass::getId).toList());

        TimetableVO vo = new TimetableVO();
        vo.setWeekStart(monday.toString());
        List<String> days = new ArrayList<>(7);
        for (int i = 0; i < 7; i++) {
            days.add(monday.plusDays(i).toString());
        }
        vo.setDays(days);
        Map<LocalTime, List<ScheduleClass>> rows = new TreeMap<>();
        for (ScheduleClass c : classes) {
            rows.computeIfAbsent(c.getStartTime(), k -> new ArrayList<>()).add(c);
        }
        rows.forEach((start, row) -> {
            TimetableVO.Slot slot = new TimetableVO.Slot();
            slot.setStartTime(hm(start));
            long endKinds = row.stream().map(ScheduleClass::getEndTime).distinct().count();
            slot.setLabel(endKinds == 1 ? hm(start) + "–" + hm(row.get(0).getEndTime()) : hm(start));
            vo.getSlots().add(slot);
            row.stream().sorted(Comparator.comparing(ScheduleClass::getWeekday).thenComparing(ScheduleClass::getId))
                    .forEach(c -> vo.getCells().add(toCell(c, counts.getOrDefault(c.getId(), 0), coachNames)));
        });
        return vo;
    }

    /** 课程详情：某班某天的一节课，及每名学员这一节的签到情况 */
    public ClassRosterVO roster(LoginUser op, Long classId, LocalDate date) {
        assertStaff(op);
        ScheduleClass c = requireClass(op, classId);
        LocalDate d = date == null ? LocalDate.now() : date;

        ClassRosterVO vo = new ClassRosterVO();
        vo.setClassId(c.getId());
        vo.setProject(c.getProject());
        vo.setCoachId(c.getCoachId());
        vo.setWeekday(c.getWeekday());
        vo.setDate(d.toString());
        vo.setStartTime(hm(c.getStartTime()));
        vo.setEndTime(hm(c.getEndTime()));
        vo.setCapacity(c.getCapacity() == null || c.getCapacity() <= 0 ? null : c.getCapacity());
        Map<Long, String> coachNames = coachNames(List.of(c.getCoachId()));
        vo.setCoachName(coachNames.get(c.getCoachId()));

        ScheduleLesson lesson = lessonOf(c.getId(), d);
        List<ClassRosterVO.Item> items = new ArrayList<>();
        if (lesson != null && ScheduleLesson.STATUS_DONE.equals(lesson.getStatus())) {
            // 已下课并处理过：以当时的逐人结果为准（之后进出班级的人不影响这一节的记录）
            vo.setProcessed(true);
            for (ScheduleLessonStudent row : lessonStudentMapper.selectList(new LambdaQueryWrapper<ScheduleLessonStudent>()
                    .eq(ScheduleLessonStudent::getLessonId, lesson.getId())
                    .orderByAsc(ScheduleLessonStudent::getId))) {
                ClassRosterVO.Item item = new ClassRosterVO.Item();
                item.setStudentId(row.getStudentId());
                item.setSource(row.getSource());
                item.setStatus(row.getStatus());
                item.setMessage(row.getMessage());
                items.add(item);
            }
        } else {
            Set<Long> onLeave = new HashSet<>();
            // v1.10.0：请假的学员当天被教练手动消了课——以消课为准，课程详情里也按正常上课显示
            List<ScheduleLeave> pending = pendingLeaves(c.getId(), d);
            Map<Long, ConsumptionRecord> manualToday = manualConsumedOn(
                    pending.stream().map(ScheduleLeave::getStudentId).toList(), d);
            for (ScheduleLeave l : pending) {
                onLeave.add(l.getStudentId());
                ClassRosterVO.Item item = new ClassRosterVO.Item();
                item.setStudentId(l.getStudentId());
                item.setSource(ScheduleLessonStudent.SOURCE_FIXED);
                if (manualToday.containsKey(l.getStudentId())) {
                    item.setStatus(STATUS_WAITING);
                    item.setMessage("教练已手动消课，按消课计");
                } else {
                    item.setStatus(ScheduleLessonStudent.STATUS_LEAVE);
                    item.setLeaveId(l.getId());
                }
                items.add(item);
            }
            for (RosterEntry e : plannedRoster(c, d)) {
                if (onLeave.contains(e.studentId())) {
                    continue;
                }
                ClassRosterVO.Item item = new ClassRosterVO.Item();
                item.setStudentId(e.studentId());
                item.setSource(e.source());
                item.setStatus(STATUS_WAITING);
                item.setBookingId(e.bookingId());
                items.add(item);
            }
        }
        Map<Long, Student> students = studentsById(items.stream().map(ClassRosterVO.Item::getStudentId).toList());
        for (ClassRosterVO.Item item : items) {
            Student s = students.get(item.getStudentId());
            if (s != null) {
                item.setName(s.getName());
                item.setLessonCount(s.getLessonCount());
                item.setUnlimited(s.hasUnlimitedCard());
            }
        }
        vo.setStudents(items);
        return vo;
    }

    /** 某教练某天的课程摘要（教练工作台「今日 / 明日课程」用） */
    public List<DashboardVO.ScheduleBrief> briefs(Long coachId, LocalDate date) {
        if (coachId == null) {
            return List.of();
        }
        LocalDate d = date == null ? LocalDate.now() : date;
        List<DashboardVO.ScheduleBrief> list = new ArrayList<>();
        for (ScheduleClass c : enabledClasses(coachId)) {
            if (!occursOn(c, d)) {
                continue;
            }
            DashboardVO.ScheduleBrief b = new DashboardVO.ScheduleBrief();
            b.setClassId(c.getId());
            b.setProject(c.getProject());
            b.setDate(d.toString());
            b.setWeekday(c.getWeekday());
            b.setStartTime(hm(c.getStartTime()));
            b.setEndTime(hm(c.getEndTime()));
            b.setStudentCount(plannedRoster(c, d).size());
            list.add(b);
        }
        list.sort(Comparator.comparing(DashboardVO.ScheduleBrief::getStartTime)
                .thenComparing(DashboardVO.ScheduleBrief::getClassId));
        return list;
    }

    /**
     * 某天某节课该到的人：固定学员（开课前就在班里、这一周没约课调走、没请假、未归档）+ 约课成功的学员。
     * 自动签到、名额计算、课程详情都以它为准。
     */
    public record RosterEntry(Long studentId, String source, Long bookingId) {
    }

    public List<RosterEntry> plannedRoster(ScheduleClass c, LocalDate d) {
        Set<Long> absent = new HashSet<>(swappedOutStudents(c.getId(), d));
        pendingLeaves(c.getId(), d).forEach(l -> absent.add(l.getStudentId()));
        List<RosterEntry> entries = new ArrayList<>();
        Set<Long> rostered = new HashSet<>();
        for (ScheduleClassStudent m : classStudentMapper.selectList(new LambdaQueryWrapper<ScheduleClassStudent>()
                .eq(ScheduleClassStudent::getClassId, c.getId())
                .orderByAsc(ScheduleClassStudent::getId))) {
            if (!joinedBefore(m, c, d)) {
                continue;
            }
            Student s = studentMapper.selectById(m.getStudentId());
            if (s == null || (s.getIsArchived() != null && s.getIsArchived() == 1) || absent.contains(s.getId())) {
                continue;
            }
            rostered.add(s.getId());
            entries.add(new RosterEntry(s.getId(), ScheduleLessonStudent.SOURCE_FIXED, null));
        }
        // v1.6.0 起固定学员也能约自己的班（报到用）：人已在名单里，不再补一行，否则自动签到会扣两次课时
        for (ScheduleBooking b : bookingMapper.selectList(new LambdaQueryWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getToClassId, c.getId())
                .eq(ScheduleBooking::getLessonDate, d)
                .eq(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED)
                .orderByAsc(ScheduleBooking::getId))) {
            if (rostered.add(b.getStudentId())) {
                entries.add(new RosterEntry(b.getStudentId(), b.getType(), b.getId()));
            }
        }
        return entries;
    }

    /** 这一周把课约到别的班去了的固定学员：他们这一周原班级的课不自动签到 */
    public List<Long> swappedOutStudents(Long classId, LocalDate d) {
        LocalDate monday = mondayOf(d);
        return bookingMapper.selectList(new LambdaQueryWrapper<ScheduleBooking>()
                        .eq(ScheduleBooking::getFromClassId, classId)
                        .eq(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED)
                        .between(ScheduleBooking::getLessonDate, monday, monday.plusDays(6)))
                .stream().map(ScheduleBooking::getStudentId).distinct().toList();
    }

    public List<ScheduleLeave> pendingLeaves(Long classId, LocalDate d) {
        return leaveMapper.selectList(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getClassId, classId)
                .eq(ScheduleLeave::getLessonDate, d)
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)
                .orderByAsc(ScheduleLeave::getId));
    }

    /** 某班某天的课次（下课后自动签到时生成）；没有则为空 */
    public ScheduleLesson lessonOf(Long classId, LocalDate d) {
        return lessonMapper.selectOne(new LambdaQueryWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getClassId, classId)
                .eq(ScheduleLesson::getLessonDate, d)
                .last("LIMIT 1"));
    }

    /** 这节课是否已被自动签到处理（v1.10.0：处理完的课次不能再请假 / 取消约课，须走教练补记请假退回） */
    public boolean lessonProcessed(Long classId, LocalDate d) {
        ScheduleLesson lesson = lessonOf(classId, d);
        return lesson != null && ScheduleLesson.STATUS_DONE.equals(lesson.getStatus());
    }

    /** 按主键取课次（v1.10.0：消课记录页补记请假时反查班级与日期用） */
    public ScheduleLesson lessonById(Long id) {
        return id == null ? null : lessonMapper.selectById(id);
    }

    /**
     * 这些学员在 d 这天已被教练手动消课的记录（v1.10.0，「以教练消课为准」）：
     * 返回「学员 ID → 当天最新一条手动消课记录（source=BATCH）」。
     * 学员端显示、课程详情名单与下课后的自动签到都用它判定：请假的学员当天被手动消了课，
     * 就按正常上课计，不再记请假、不再重复扣课时。
     */
    public Map<Long, ConsumptionRecord> manualConsumedOn(Collection<Long> studentIds, LocalDate d) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        List<ConsumptionRecord> records = consumptionMapper.selectList(new LambdaQueryWrapper<ConsumptionRecord>()
                .in(ConsumptionRecord::getStudentId, studentIds)
                .eq(ConsumptionRecord::getSource, ConsumptionRecord.SOURCE_BATCH)
                .ge(ConsumptionRecord::getConsumeTime, d.atStartOfDay())
                .lt(ConsumptionRecord::getConsumeTime, d.plusDays(1).atStartOfDay())
                .orderByDesc(ConsumptionRecord::getId));
        Map<Long, ConsumptionRecord> latest = new HashMap<>();
        for (ConsumptionRecord r : records) {
            latest.putIfAbsent(r.getStudentId(), r);   // 已按 ID 倒序：每人取最新一条
        }
        return latest;
    }

    /** 开课前就在班里，这一节才算这个学员的；开课后才加入的不算 */
    private boolean joinedBefore(ScheduleClassStudent m, ScheduleClass c, LocalDate d) {
        return m.getCreatedAt() != null && m.getCreatedAt().isBefore(lessonStart(c, d));
    }

    /** 启用中的班级；coachId 为空表示全部教练 */
    private List<ScheduleClass> enabledClasses(Long coachId) {
        return classMapper.selectList(new LambdaQueryWrapper<ScheduleClass>()
                .eq(ScheduleClass::getStatus, 1)
                .eq(coachId != null, ScheduleClass::getCoachId, coachId)
                .orderByAsc(ScheduleClass::getStartTime)
                .orderByAsc(ScheduleClass::getWeekday)
                .orderByAsc(ScheduleClass::getId));
    }

    // ==================== 学员端：课程内容、约课可选班级 ====================

    /** 学员端「课程内容」：本人今天起 days 天内要上的课（固定班级 + 约课），带状态和可做的操作 */
    public List<MeCourseVO> upcomingOfStudent(Student student, int days) {
        LocalDate today = LocalDate.now();
        LocalDate until = today.plusDays(days - 1L);
        LocalDateTime now = LocalDateTime.now();
        int reward = Math.max(configService.dailyPointReward(), 0);
        // 发放日重新读库：调用方手里的 Student 可能是签到消课之前取的旧对象
        Student fresh = studentMapper.selectById(student.getId());
        boolean rewardedToday = fresh != null && today.equals(fresh.getLastPointRewardDate());

        Map<Long, ScheduleClass> fixed = fixedClassesOf(student.getId());
        Map<Long, ScheduleClassStudent> memberships = membershipsOf(student.getId());
        record Planned(ScheduleClass c, LocalDate d, String type, Long bookingId) {
        }
        List<Planned> planned = new ArrayList<>();
        for (LocalDate d = today; !d.isAfter(until); d = d.plusDays(1)) {
            for (ScheduleClass c : fixed.values()) {
                if (!occursOn(c, d) || !joinedBefore(memberships.get(c.getId()), c, d)
                        || swappedOutStudents(c.getId(), d).contains(student.getId())) {
                    continue;
                }
                planned.add(new Planned(c, d, ScheduleLessonStudent.SOURCE_FIXED, null));
            }
        }
        for (ScheduleBooking b : bookingMapper.selectList(new LambdaQueryWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getStudentId, student.getId())
                .between(ScheduleBooking::getLessonDate, today, until)
                .in(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED, ScheduleBooking.STATUS_WAITING))) {
            ScheduleClass c = classMapper.selectById(b.getToClassId());
            // 候补补进后约课记录的类型仍是候补，按状态算：已约上的就是约课
            if (c != null && Integer.valueOf(1).equals(c.getStatus())) {
                String type = ScheduleBooking.STATUS_BOOKED.equals(b.getStatus())
                        ? ScheduleBooking.TYPE_BOOKING : ScheduleBooking.TYPE_WAITLIST;
                // v1.6.0：约的是自己的固定班级（报到用）——合并进已有的固定课那一条，不出现两节同样的课
                int at = -1;
                for (int i = 0; i < planned.size(); i++) {
                    Planned p = planned.get(i);
                    if (p.c().getId().equals(c.getId()) && p.d().equals(b.getLessonDate())) {
                        at = i;
                        break;
                    }
                }
                if (at >= 0) {
                    if (ScheduleBooking.TYPE_BOOKING.equals(type)) {
                        planned.set(at, new Planned(c, b.getLessonDate(), type, b.getId()));
                    }
                    continue;
                }
                planned.add(new Planned(c, b.getLessonDate(), type, b.getId()));
            }
        }
        planned.sort(Comparator.comparing((Planned p) -> p.d())
                .thenComparing(p -> p.c().getStartTime()).thenComparing(Planned::bookingId,
                        Comparator.nullsLast(Comparator.naturalOrder())));

        Map<String, ScheduleLeave> leaves = new HashMap<>();
        for (ScheduleLeave l : leaveMapper.selectList(new LambdaQueryWrapper<ScheduleLeave>()
                .eq(ScheduleLeave::getStudentId, student.getId())
                .between(ScheduleLeave::getLessonDate, today, until)
                .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING))) {
            leaves.put(l.getClassId() + "|" + l.getLessonDate(), l);
        }
        // v1.10.0：学员当天已被教练手动消课——请假与消课冲突时以消课为准，不再显示「已请假」
        boolean consumedToday = manualConsumedOn(List.of(student.getId()), today).containsKey(student.getId());
        Map<Long, String> coachNames = coachNames(planned.stream().map(p -> p.c().getCoachId()).distinct().toList());

        List<MeCourseVO> list = new ArrayList<>();
        for (Planned p : planned) {
            ScheduleClass c = p.c();
            LocalDate d = p.d();
            MeCourseVO v = new MeCourseVO();
            v.setClassId(c.getId());
            v.setDate(d.toString());
            v.setWeekday(c.getWeekday());
            v.setStartTime(hm(c.getStartTime()));
            v.setEndTime(hm(c.getEndTime()));
            v.setProject(c.getProject());
            v.setCoachName(coachNames.get(c.getCoachId()));
            v.setReward(reward);
            v.setRewardedToday(rewardedToday);
            v.setType(p.type());
            v.setBookingId(p.bookingId());
            String status = STATUS_WAITING_LIST;
            if (!ScheduleBooking.TYPE_WAITLIST.equals(p.type())) {
                status = STATUS_WAITING;
                ScheduleLesson lesson = lessonOf(c.getId(), d);
                if (lesson != null && ScheduleLesson.STATUS_DONE.equals(lesson.getStatus())) {
                    ScheduleLessonStudent row = lessonStudentMapper.selectOne(new LambdaQueryWrapper<ScheduleLessonStudent>()
                            .eq(ScheduleLessonStudent::getLessonId, lesson.getId())
                            .eq(ScheduleLessonStudent::getStudentId, student.getId())
                            .last("LIMIT 1"));
                    if (row != null) {
                        status = row.getStatus();
                    }
                } else {
                    ScheduleLeave leave = leaves.get(c.getId() + "|" + d);
                    if (leave != null && !consumedToday) {
                        status = ScheduleLessonStudent.STATUS_LEAVE;
                        v.setLeaveId(leave.getId());
                    }
                }
            }
            v.setStatus(status);
            // v1.10.0（V1.10.0 需求文档）：当天的课当天内都可以请假（下课自动签到处理完为止），
            // 非当天的课仍须上课 1 小时前；教练已手动消课的不再提供请假
            boolean sameDay = d.equals(today);
            boolean leaveWindow = (sameDay || now.isBefore(lessonStart(c, d).minusHours(1))) && !consumedToday;
            v.setCanLeave(ScheduleLessonStudent.SOURCE_FIXED.equals(p.type()) && STATUS_WAITING.equals(status)
                    && leaveWindow);
            v.setCanCancelBooking(p.bookingId() != null && (ScheduleBooking.TYPE_WAITLIST.equals(p.type())
                    ? now.isBefore(lessonStart(c, d))
                    : STATUS_WAITING.equals(status) && (sameDay || now.isBefore(lessonStart(c, d)))));
            list.add(v);
        }
        return list;
    }

    /**
     * 学员端「约课」可选的班级：本人所在分馆今天起 days 天内的每一节课，及名额情况。
     * 最多提前一周，所以 days 传 8（今天到第 7 天）；当天的课须在上课 1 小时前约。
     */
    public List<BookingOptionVO> bookingOptions(Student student, int days) {
        LocalDate today = LocalDate.now();
        LocalDate until = today.plusDays(days);
        LocalDateTime now = LocalDateTime.now();
        List<ScheduleClass> classes = classMapper.selectList(new LambdaQueryWrapper<ScheduleClass>()
                .eq(ScheduleClass::getStatus, 1)
                .eq(ScheduleClass::getBranchId, student.getBranchId() == null ? BranchScope.of(null) : student.getBranchId())
                .orderByAsc(ScheduleClass::getStartTime)
                .orderByAsc(ScheduleClass::getWeekday));
        Map<Long, ScheduleClassStudent> memberships = membershipsOf(student.getId());
        Map<String, ScheduleBooking> bookings = new HashMap<>();
        for (ScheduleBooking b : bookingMapper.selectList(new LambdaQueryWrapper<ScheduleBooking>()
                .eq(ScheduleBooking::getStudentId, student.getId())
                .between(ScheduleBooking::getLessonDate, today, until)
                .in(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED, ScheduleBooking.STATUS_WAITING))) {
            bookings.put(b.getToClassId() + "|" + b.getLessonDate(), b);
        }
        Map<Long, String> coachNames = coachNames(classes.stream().map(ScheduleClass::getCoachId).distinct().toList());

        Map<LocalDate, List<BookingOptionVO.FromOption>> fromOptionsByDay = new HashMap<>();
        List<BookingOptionVO> list = new ArrayList<>();
        for (LocalDate d = today; !d.isAfter(until); d = d.plusDays(1)) {
            for (ScheduleClass c : classes) {
                // v1.7.0：自己的固定班级不再出现在约课列表——首页已显示这些课，约课处只提供别人的班
                if (!occursOn(c, d) || memberships.containsKey(c.getId())) {
                    continue;
                }
                ScheduleBooking mine = bookings.get(c.getId() + "|" + d);
                boolean inClass = mine != null;
                Integer seatsLeft = c.getCapacity() == null || c.getCapacity() <= 0
                        ? null : c.getCapacity() - plannedRoster(c, d).size();
                boolean inWindow = now.isBefore(lessonStart(c, d).minusHours(1));
                boolean full = seatsLeft != null && seatsLeft <= 0;
                boolean mineBooked = mine != null && ScheduleBooking.STATUS_BOOKED.equals(mine.getStatus());
                boolean mineWaiting = mine != null && ScheduleBooking.STATUS_WAITING.equals(mine.getStatus());

                BookingOptionVO v = new BookingOptionVO();
                v.setClassId(c.getId());
                v.setDate(d.toString());
                v.setWeekday(c.getWeekday());
                v.setStartTime(hm(c.getStartTime()));
                v.setEndTime(hm(c.getEndTime()));
                v.setProject(c.getProject());
                v.setCoachName(coachNames.get(c.getCoachId()));
                v.setCapacity(c.getCapacity() == null || c.getCapacity() <= 0 ? null : c.getCapacity());
                v.setSeatsLeft(inClass ? null : Math.max(seatsLeft == null ? 0 : seatsLeft, 0));
                v.setMine(inClass);
                if (mine != null) {
                    v.setBookingId(mine.getId());
                    v.setBookingStatus(mine.getStatus());
                }
                v.setBookable(!mineBooked && !mineWaiting && inWindow && !full);
                v.setWaitlistable(!mineBooked && !mineWaiting && inWindow && full);
                if (v.isBookable() || v.isWaitlistable()) {
                    // 这一天可调换的原课程对每个目标班都一样，算一次再各自去掉目标班自己
                    List<BookingOptionVO.FromOption> fromOptions = fromOptionsByDay.computeIfAbsent(d,
                            day -> fromOptionsOf(student, day));
                    v.setFromOptions(fromOptions.stream()
                            .filter(o -> !Objects.equals(o.getClassId(), c.getId())).toList());
                }
                v.setNote(!inWindow ? "已过约课时间" : null);
                list.add(v);
            }
        }
        return list;
    }

    /**
     * 约课时可以调换的原班级（d 所在的那一周）：本人这一周的固定课程里还没上（没结束、没请假、没约走）的那几节。
     * 约课只改当次——被调换的那一节原课不自动签到。
     */
    public List<BookingOptionVO.FromOption> fromOptionsOf(Student student, LocalDate d) {
        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        LocalDate monday = mondayOf(d);
        Map<Long, ScheduleClassStudent> memberships = membershipsOf(student.getId());
        List<BookingOptionVO.FromOption> options = new ArrayList<>();
        for (ScheduleClass c : fixedClassesOf(student.getId()).values()) {
            LocalDate occ = monday.plusDays(c.getWeekday() - 1L);
            if (occ.isBefore(today) || !now.isBefore(lessonEnd(c, occ)) || !occursOn(c, occ)
                    || !joinedBefore(memberships.get(c.getId()), c, occ)
                    || swappedOutStudents(c.getId(), occ).contains(student.getId())) {
                continue;
            }
            ScheduleLeave leave = leaveMapper.selectOne(new LambdaQueryWrapper<ScheduleLeave>()
                    .eq(ScheduleLeave::getClassId, c.getId())
                    .eq(ScheduleLeave::getStudentId, student.getId())
                    .eq(ScheduleLeave::getLessonDate, occ)
                    .eq(ScheduleLeave::getStatus, ScheduleLeave.STATUS_PENDING)
                    .last("LIMIT 1"));
            if (leave != null) {
                continue;
            }
            BookingOptionVO.FromOption option = new BookingOptionVO.FromOption();
            option.setClassId(c.getId());
            option.setLabel(weekdayName(c.getWeekday()) + " " + occ.getMonthValue() + "月" + occ.getDayOfMonth() + "日 "
                    + hm(c.getStartTime()) + "–" + hm(c.getEndTime()) + " " + c.getProject());
            options.add(option);
        }
        return options;
    }

    /** 固定班级 ID 集合（约课时判断「是否已在班内」用） */
    public Set<Long> fixedClassIdsOf(Long studentId) {
        return membershipsOf(studentId).keySet();
    }

    /** 本人今天还没下的一节课（消课预检提示用），如「周四 18:00–19:30 跆拳道」；没有则为空 */
    public String todayHint(Student student) {
        for (MeCourseVO v : upcomingOfStudent(student, 1)) {
            if (ScheduleLessonStudent.SOURCE_FIXED.equals(v.getType()) && STATUS_WAITING.equals(v.getStatus())) {
                return weekdayName(v.getWeekday()) + " " + v.getStartTime() + "–" + v.getEndTime() + " " + v.getProject();
            }
        }
        return null;
    }

    /** 学员的全部班级（含已停用），列表 / 详情 / 编辑表单的「课程时间」 */
    public Map<Long, List<StudentClassVO>> classesOfStudents(Collection<Long> studentIds) {
        Map<Long, List<StudentClassVO>> result = new HashMap<>();
        List<Long> ids = studentIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return result;
        }
        List<ScheduleClassStudent> memberships = classStudentMapper.selectList(
                new LambdaQueryWrapper<ScheduleClassStudent>().in(ScheduleClassStudent::getStudentId, ids));
        if (memberships.isEmpty()) {
            return result;
        }
        Map<Long, ScheduleClass> classes = classMapper.selectBatchIds(
                        memberships.stream().map(ScheduleClassStudent::getClassId).distinct().toList())
                .stream().collect(Collectors.toMap(ScheduleClass::getId, c -> c));
        Map<Long, String> coachNames = coachNames(classes.values().stream().map(ScheduleClass::getCoachId).distinct().toList());
        for (ScheduleClassStudent m : memberships) {
            ScheduleClass c = classes.get(m.getClassId());
            if (c == null) {
                continue;
            }
            StudentClassVO v = new StudentClassVO();
            v.setClassId(c.getId());
            v.setWeekday(c.getWeekday());
            v.setStartTime(hm(c.getStartTime()));
            v.setEndTime(hm(c.getEndTime()));
            v.setProject(c.getProject());
            v.setCoachName(coachNames.get(c.getCoachId()));
            v.setStatus(c.getStatus());
            result.computeIfAbsent(m.getStudentId(), k -> new ArrayList<>()).add(v);
        }
        result.values().forEach(l -> l.sort(Comparator.comparing(StudentClassVO::getWeekday)
                .thenComparing(StudentClassVO::getStartTime)));
        return result;
    }

    /**
     * 消课记录导出里的「开课时间 / 截止时间」（v1.4.0）：自动签到的记录直接取对应课次；
     * 手工消课取该学员当天按周课表该上的、开始时间最接近消课时间的那一节。没有排课返回 null。
     */
    public LocalTime[] timesOf(ConsumptionRecord r) {
        if (r.getConsumeTime() == null) {
            return null;
        }
        if (r.getScheduleLessonId() != null) {
            ScheduleLesson lesson = lessonMapper.selectById(r.getScheduleLessonId());
            if (lesson != null) {
                return new LocalTime[]{lesson.getStartTime(), lesson.getEndTime()};
            }
        }
        LocalDate d = r.getConsumeTime().toLocalDate();
        ScheduleClass best = null;
        long bestGap = Long.MAX_VALUE;
        for (ScheduleClass c : classesOfStudents(List.of(r.getStudentId())).getOrDefault(r.getStudentId(), List.of())
                .stream().map(v -> classMapper.selectById(v.getClassId())).filter(Objects::nonNull).toList()) {
            if (c.getStartTime() == null) {
                continue;
            }
            long gap = Math.abs(Duration.between(d.atTime(c.getStartTime()), r.getConsumeTime()).toMinutes());
            if (gap < bestGap) {
                bestGap = gap;
                best = c;
            }
        }
        return best == null ? null : new LocalTime[]{best.getStartTime(), best.getEndTime()};
    }

    // ==================== 内部工具 ====================

    private record Form(String project, int weekday, LocalTime start, LocalTime end, Integer capacity) {
        static Form of(ScheduleClass c) {
            return new Form(c.getProject(), c.getWeekday(), c.getStartTime(), c.getEndTime(), c.getCapacity());
        }
    }

    private Form validate(ScheduleClassDTO dto, Form current) {
        String project = notBlank(dto.getProject()) ? dto.getProject().trim() : current == null ? null : current.project();
        if (project == null) {
            throw BusinessException.bad("请选择课程类型");
        }
        dictService.assertValid(DictItem.TYPE_PROJECT, project);
        Integer weekday = dto.getWeekday() != null ? dto.getWeekday() : current == null ? null : current.weekday();
        if (weekday == null || weekday < 1 || weekday > 7) {
            throw BusinessException.bad("请选择周几");
        }
        LocalTime start = notBlank(dto.getStartTime()) ? parseTime(dto.getStartTime(), "上课时间")
                : current == null ? null : current.start();
        LocalTime end = notBlank(dto.getEndTime()) ? parseTime(dto.getEndTime(), "下课时间")
                : current == null ? null : current.end();
        if (start == null) {
            throw BusinessException.bad("请选择上课时间");
        }
        if (end == null) {
            throw BusinessException.bad("请选择下课时间");
        }
        if (!end.isAfter(start)) {
            throw BusinessException.bad("结束时间须晚于开始时间");
        }
        if (dto.getCapacity() != null && dto.getCapacity() < 0) {
            throw BusinessException.bad("最高人数不能为负数");
        }
        // 0 = 不限人数；不传 = 保持原值
        Integer capacity = dto.getCapacity() != null ? (dto.getCapacity() == 0 ? null : dto.getCapacity())
                : current == null ? null : current.capacity();
        return new Form(project, weekday, start, end, capacity);
    }

    private LocalTime parseTime(String text, String label) {
        try {
            return LocalTime.parse(text.trim(), HM);
        } catch (Exception e) {
            throw BusinessException.bad(label + "格式应为 HH:mm");
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /**
     * 新排的课从哪天开始算：今天。但如果今天就是上课日且已经下课，从明天起算——
     * 排课时这节课已经结束了，不能回头把它当作上过的课补签到。
     */
    private static LocalDate firstValidDate(int weekday, LocalTime end) {
        LocalDate today = LocalDate.now();
        return weekday == weekdayOf(today) && !end.isAfter(LocalTime.now()) ? today.plusDays(1) : today;
    }

    /**
     * 改了周几或时间后的生效日期：只要原来的上课日或新的上课日是今天，就从明天起算。
     * 当天的课可能已经按原时间签到过，改时间不能再签一次。
     */
    private static LocalDate nextValidDate(int oldWeekday, int newWeekday, LocalTime end) {
        int today = weekdayOf(LocalDate.now());
        return oldWeekday == today || newWeekday == today ? LocalDate.now().plusDays(1) : firstValidDate(newWeekday, end);
    }

    /** 同一名教练同一周几的上课时间不能重叠（唯一索引只拦「同一开始时间」，重叠要在这里判） */
    private void assertSlotFree(Long coachId, Form form, Long excludeId) {
        for (ScheduleClass other : classMapper.selectList(new LambdaQueryWrapper<ScheduleClass>()
                .eq(ScheduleClass::getCoachId, coachId)
                .eq(ScheduleClass::getWeekday, form.weekday())
                .ne(excludeId != null, ScheduleClass::getId, excludeId))) {
            boolean overlap = form.start().isBefore(other.getEndTime()) && other.getStartTime().isBefore(form.end());
            if (overlap) {
                throw BusinessException.bad("该教练这个时段已有班级（" + slotLabel(other) + " " + other.getProject() + "），请换一个时间");
            }
        }
    }

    private List<Student> pickableStudents(List<Long> studentIds, LoginUser op, Long coachId) {
        if (studentIds == null || studentIds.isEmpty()) {
            return List.of();
        }
        List<Long> ids = studentIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Student> students = studentMapper.selectList(new LambdaQueryWrapper<Student>().in(Student::getId, ids));
        if (students.size() != new HashSet<>(ids).size()) {
            throw BusinessException.bad("有学员不存在或不属于本馆，请重新选择");
        }
        if (students.stream().anyMatch(s -> s.getIsArchived() != null && s.getIsArchived() == 1)) {
            throw BusinessException.bad("不能选择已归档的学员");
        }
        if (RoleConst.COACH.equals(op.getRole())
                && students.stream().anyMatch(s -> !studentCoachService.isCoachOf(coachId, s))) {
            throw BusinessException.forbidden("只能选择自己所带的学员");
        }
        return students;
    }

    /** 班级权限：教练只能操作自己的班；分馆长及以上本馆内都可（越权与不存在统一 403）。教练补记请假（v1.7.0）也走这里 */
    public ScheduleClass requireClass(LoginUser op, Long id) {
        ScheduleClass c = id == null ? null : classMapper.selectById(id);
        // 越权与不存在统一按 403 处理，不暴露别的分馆 / 别的教练是否有这个班
        if (c == null) {
            throw BusinessException.forbidden("班级不存在或无权查看");
        }
        if (RoleConst.COACH.equals(op.getRole()) && !Objects.equals(c.getCoachId(), requireCoachProfile(op))) {
            throw BusinessException.forbidden("只能查看和操作自己的班级");
        }
        return c;
    }

    private Coach requireCoach(Long coachId, boolean active) {
        Coach coach = coachMapper.selectById(coachId);
        if (coach == null || (coach.getIsDeleted() != null && coach.getIsDeleted() == 1)) {
            throw BusinessException.bad("上课教练不存在");
        }
        if (active && (coach.getStatus() == null || coach.getStatus() != 1)) {
            throw BusinessException.bad("上课教练已停用");
        }
        return coach;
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

    private Set<Long> memberIds(Long classId) {
        return classStudentMapper.selectList(new LambdaQueryWrapper<ScheduleClassStudent>()
                        .eq(ScheduleClassStudent::getClassId, classId))
                .stream().map(ScheduleClassStudent::getStudentId).collect(Collectors.toSet());
    }

    /** 班里未归档的固定学员 ID */
    private List<Long> activeFixedIds(Long classId) {
        Set<Long> ids = memberIds(classId);
        if (ids.isEmpty()) {
            return List.of();
        }
        return studentMapper.selectList(new LambdaQueryWrapper<Student>()
                        .select(Student::getId).in(Student::getId, ids).eq(Student::getIsArchived, 0))
                .stream().map(Student::getId).sorted().toList();
    }

    private Map<Long, Integer> activeCountByClass(List<Long> classIds) {
        Map<Long, Integer> counts = new HashMap<>();
        if (classIds.isEmpty()) {
            return counts;
        }
        List<ScheduleClassStudent> memberships = classStudentMapper.selectList(
                new LambdaQueryWrapper<ScheduleClassStudent>().in(ScheduleClassStudent::getClassId, classIds));
        Set<Long> active = studentsById(memberships.stream().map(ScheduleClassStudent::getStudentId).toList()).keySet();
        for (ScheduleClassStudent m : memberships) {
            if (active.contains(m.getStudentId())) {
                counts.merge(m.getClassId(), 1, Integer::sum);
            }
        }
        return counts;
    }

    /** 学员 ID → 在册学员（已归档的不在结果里） */
    private Map<Long, Student> studentsById(Collection<Long> studentIds) {
        List<Long> ids = studentIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return studentMapper.selectList(new LambdaQueryWrapper<Student>().in(Student::getId, ids)).stream()
                .filter(s -> s.getIsArchived() == null || s.getIsArchived() == 0)
                .collect(Collectors.toMap(Student::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private Map<Long, String> coachNames(Collection<Long> coachIds) {
        List<Long> ids = coachIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return coachMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Coach::getId, Coach::getName, (a, b) -> a));
    }

    /** 学员的启用中的固定班级：班级 ID → 班级 */
    private Map<Long, ScheduleClass> fixedClassesOf(Long studentId) {
        Set<Long> ids = membershipsOf(studentId).keySet();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return classMapper.selectBatchIds(ids).stream()
                .filter(c -> Integer.valueOf(1).equals(c.getStatus()))
                .collect(Collectors.toMap(ScheduleClass::getId, c -> c, (a, b) -> a, LinkedHashMap::new));
    }

    private Map<Long, ScheduleClassStudent> membershipsOf(Long studentId) {
        return classStudentMapper.selectList(new LambdaQueryWrapper<ScheduleClassStudent>()
                        .eq(ScheduleClassStudent::getStudentId, studentId))
                .stream().collect(Collectors.toMap(ScheduleClassStudent::getClassId, m -> m, (a, b) -> a));
    }

    private ScheduleClassVO toVO(ScheduleClass c) {
        List<ScheduleClassStudent> memberships = classStudentMapper.selectList(
                new LambdaQueryWrapper<ScheduleClassStudent>().eq(ScheduleClassStudent::getClassId, c.getId()));
        Map<Long, Student> students = studentsById(memberships.stream().map(ScheduleClassStudent::getStudentId).toList());
        List<ScheduleClassVO.StudentRef> refs = memberships.stream()
                .filter(m -> students.containsKey(m.getStudentId()))
                .map(m -> {
                    Student s = students.get(m.getStudentId());
                    ScheduleClassVO.StudentRef ref = new ScheduleClassVO.StudentRef();
                    ref.setStudentId(s.getId());
                    ref.setName(s.getName());
                    ref.setProject(s.getProject());
                    ref.setLessonCount(s.getLessonCount());
                    ref.setUnlimited(s.hasUnlimitedCard());
                    return ref;
                }).toList();
        ScheduleClassVO vo = toVO(c, refs, refs.size(), coachNames(List.of(c.getCoachId())));
        vo.setValidFrom(c.getValidFrom());
        return vo;
    }

    private ScheduleClassVO toVO(ScheduleClass c, List<ScheduleClassVO.StudentRef> students, int count,
                                 Map<Long, String> coachNames) {
        ScheduleClassVO vo = new ScheduleClassVO();
        vo.setClassId(c.getId());
        vo.setCoachId(c.getCoachId());
        vo.setCoachName(coachNames.get(c.getCoachId()));
        vo.setProject(c.getProject());
        vo.setWeekday(c.getWeekday());
        vo.setStartTime(hm(c.getStartTime()));
        vo.setEndTime(hm(c.getEndTime()));
        vo.setCapacity(c.getCapacity() == null || c.getCapacity() <= 0 ? null : c.getCapacity());
        vo.setStatus(c.getStatus());
        vo.setStudentCount(count);
        vo.setStudents(students);
        return vo;
    }

    private TimetableVO.Cell toCell(ScheduleClass c, int count, Map<Long, String> coachNames) {
        TimetableVO.Cell cell = new TimetableVO.Cell();
        cell.setClassId(c.getId());
        cell.setWeekday(c.getWeekday());
        cell.setStartTime(hm(c.getStartTime()));
        cell.setEndTime(hm(c.getEndTime()));
        cell.setProject(c.getProject());
        cell.setCoachId(c.getCoachId());
        cell.setCoachName(coachNames.get(c.getCoachId()));
        cell.setCapacity(c.getCapacity() == null || c.getCapacity() <= 0 ? null : c.getCapacity());
        cell.setStudentCount(count);
        return cell;
    }
}
