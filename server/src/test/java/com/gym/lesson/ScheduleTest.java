package com.gym.lesson;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.ScheduleClassDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.vo.ScheduleClassVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 排课（v1.5.0 重做，PRD 4.14 FR-16）：每周循环的班级。
 * 教练只看 / 只排自己的班、只能选自己所带的学员；管理侧须指定在职教练，同一教练的上课时间不能重叠；
 * 最高人数可随时调整；删除班级连同名单一起删除。
 */
class ScheduleTest extends ServiceTestBase {

    @Autowired
    private ScheduleService scheduleService;

    private ScheduleClassDTO dto(int weekday, String start, String end, Long coachId, Long... studentIds) {
        ScheduleClassDTO d = new ScheduleClassDTO();
        d.setProject("跆拳道");
        d.setWeekday(weekday);
        d.setStartTime(start);
        d.setEndTime(end);
        d.setCoachId(coachId);
        d.setStudentIds(List.of(studentIds));
        return d;
    }

    /** 从今天起下一个周几是 weekday 的日期 */
    private static LocalDate next(int weekday) {
        return LocalDate.now().with(TemporalAdjusters.nextOrSame(DayOfWeek.of(weekday)));
    }

    @Test
    void coachSeesOnlyOwnClassesWhileManagerSeesAll() {
        Coach me = insertCoach("排课甲教练");
        Coach other = insertCoach("排课乙教练");
        Student s1 = insertStudent("排课学员一", 10, me.getId());
        Student s2 = insertStudent("排课学员二", 10, me.getId());
        int weekday = LocalDate.now().plusDays(3).getDayOfWeek().getValue();

        ScheduleClassVO created = scheduleService.create(coach(me.getId()),
                dto(weekday, "18:00", "19:30", other.getId(), s1.getId(), s2.getId()));
        assertEquals(me.getId(), created.getCoachId(), "教练排课时入参里的 coachId 不生效");
        assertEquals(2, created.getStudentCount());
        assertNull(created.getCapacity(), "没填最高人数 = 不限人数");

        assertEquals(1, scheduleService.timetable(coach(me.getId()), null, null).getCells().size());
        assertTrue(scheduleService.timetable(coach(other.getId()), null, null).getCells().isEmpty(), "别的教练看不到");
        assertEquals(1, scheduleService.timetable(manager(), me.getId(), null).getCells().size(), "管理侧可按教练筛选");
        assertEquals(1, scheduleService.timetable(manager(), null, null).getCells().size(), "管理侧看全馆课程总表");

        // 工作台提醒：那一天有课、带周几；换一天没有
        assertEquals(1, scheduleService.briefs(me.getId(), next(weekday)).size());
        assertEquals(weekday, scheduleService.briefs(me.getId(), next(weekday)).get(0).getWeekday());
        assertTrue(scheduleService.briefs(me.getId(), next(weekday).plusDays(1)).isEmpty());
    }

    @Test
    void managerMustPickActiveCoachWithValidAndNonOverlappingTimes() {
        Coach me = insertCoach("校验教练");
        Student s = insertStudent("校验学员", 10, me.getId());

        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(2, "18:00", "19:30", null, s.getId()))).getMessage().contains("上课教练"));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(2, "19:00", "19:00", me.getId(), s.getId()))).getMessage().contains("晚于开始时间"));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(2, "6pm", "7pm", me.getId(), s.getId()))).getMessage().contains("HH:mm"));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(8, "18:00", "19:30", me.getId(), s.getId()))).getMessage().contains("周几"));

        ScheduleClassDTO unknown = dto(2, "18:00", "19:30", me.getId(), s.getId());
        unknown.setProject("不存在的项目");
        assertThrows(BusinessException.class, () -> scheduleService.create(manager(), unknown));

        Coach disabled = insertCoach("停用排课教练");
        coachMapper.update(null, new LambdaUpdateWrapper<Coach>()
                .eq(Coach::getId, disabled.getId()).set(Coach::getStatus, 0));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(2, "18:00", "19:30", disabled.getId(), s.getId()))).getMessage().contains("已停用"));

        // 同一名教练同一周几的上课时间不能重叠；别的教练同一时间可以
        scheduleService.create(manager(), dto(2, "18:00", "19:30", me.getId(), s.getId()));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(2, "19:00", "20:00", me.getId(), s.getId()))).getMessage().contains("已有班级"));
        Coach another = insertCoach("不冲突教练");
        scheduleService.create(manager(), dto(2, "18:00", "19:30", another.getId(), s.getId()));
        assertEquals(2, classMapper.selectCount(null), "别的教练同一时间可以排");
    }

    @Test
    void coachCanOnlyUseOwnStudentsAndOwnClasses() {
        Coach me = insertCoach("范围甲教练");
        Coach other = insertCoach("范围乙教练");
        Student theirs = insertStudent("乙的学员", 10, other.getId());

        BusinessException ex = assertThrows(BusinessException.class, () -> scheduleService.create(
                coach(me.getId()), dto(3, "18:00", "19:30", null, theirs.getId())));
        assertEquals(403, ex.getCode());
        assertEquals(0, classMapper.selectCount(null));

        // 归档学员不能排课
        Student archived = insertStudent("归档学员", 10, me.getId());
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, archived.getId()).set(Student::getIsArchived, 1));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(
                coach(me.getId()), dto(3, "18:00", "19:30", null, archived.getId()))).getMessage().contains("归档"));

        // 别的教练的班：看不到、删不掉；管理侧可删，连同名单一起
        scheduleService.create(coach(other.getId()), dto(3, "18:00", "19:30", null, theirs.getId()));
        Long id = classMapper.selectList(null).get(0).getId();
        assertEquals(403, assertThrows(BusinessException.class,
                () -> scheduleService.roster(coach(me.getId()), id, null)).getCode());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> scheduleService.delete(coach(me.getId()), id)).getCode());
        // 课程详情：下周这节课的名单（下周三肯定还没上）
        assertEquals(1, scheduleService.roster(coach(other.getId()), id, next(3).plusWeeks(1)).getStudents().size());

        scheduleService.delete(manager(), id);
        assertEquals(0, classMapper.selectCount(null));
        assertEquals(0, classStudentMapper.selectCount(null));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> scheduleService.delete(manager(), id)).getCode(), "重复删除提示不存在");

        // 学员角色不能用排课
        assertEquals(403, assertThrows(BusinessException.class, () -> scheduleService.timetable(
                studentUser(theirs.getId()), null, null)).getCode());
    }
}
