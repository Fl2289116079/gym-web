package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.ScheduleUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.vo.DashboardVO;
import com.gym.lesson.vo.ScheduleVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 排课（PRD 4.14 FR-16）：教练只看/只排自己的课、只能选自己所带的学员；
 * 每周重复按周生成多节；管理侧须指定在职教练；取消课后名单一并删除。
 */
class ScheduleTest extends ServiceTestBase {

    @Autowired
    private ScheduleService scheduleService;

    private ScheduleUpsertDTO dto(LocalDate date, String start, String end, Long coachId, Long... studentIds) {
        ScheduleUpsertDTO d = new ScheduleUpsertDTO();
        d.setDate(date);
        d.setStartTime(start);
        d.setEndTime(end);
        d.setProject("跆拳道");
        d.setCoachId(coachId);
        d.setStudentIds(List.of(studentIds));
        return d;
    }

    @Test
    void coachSeesOnlyOwnClasses() {
        Coach me = insertCoach("排课甲教练");
        Coach other = insertCoach("排课乙教练");
        Student s1 = insertStudent("排课学员一", 10, me.getId());
        Student s2 = insertStudent("排课学员二", 10, me.getId());
        LocalDate today = LocalDate.now();

        assertEquals(1, scheduleService.create(coach(me.getId()),
                dto(today, "18:00", "19:30", other.getId(), s1.getId(), s2.getId())),
                "教练排课时入参里的 coachId 不生效");

        List<ScheduleVO> mine = scheduleService.listOfDay(today, null, coach(me.getId()));
        assertEquals(1, mine.size());
        assertEquals("跆拳道", mine.get(0).getProject());
        assertEquals("18:00", mine.get(0).getStartTime());
        assertEquals("19:30", mine.get(0).getEndTime());
        assertEquals(me.getId(), mine.get(0).getCoachId());
        assertEquals(2, mine.get(0).getStudentCount());
        assertEquals("排课学员一", mine.get(0).getStudents().get(0).getName());

        assertTrue(scheduleService.listOfDay(today, null, coach(other.getId())).isEmpty(), "别的教练看不到");
        assertEquals(1, scheduleService.listOfDay(today, me.getId(), manager()).size(), "管理侧可按教练筛选");
        assertEquals(1, scheduleService.listOfDay(today, null, manager()).size(), "管理侧看全馆");

        // 工作台提醒数据：今日有课、明日无课
        assertEquals(1, scheduleService.briefsOf(me.getId(), today).size());
        assertTrue(scheduleService.briefsOf(me.getId(), today.plusDays(1)).isEmpty());
    }

    @Test
    void weeklyRepeatCreatesOneClassPerWeek() {
        Coach me = insertCoach("重复排课教练");
        Student s = insertStudent("重复排课学员", 10, me.getId());
        LocalDate today = LocalDate.now();

        ScheduleUpsertDTO d = dto(today, "10:00", null, null, s.getId());
        d.setRepeatUntil(today.plusDays(21));
        assertEquals(4, scheduleService.create(coach(me.getId()), d), "当天起每周一节，共 4 节");

        assertEquals(1, scheduleService.listOfDay(today, null, coach(me.getId())).size());
        assertEquals(1, scheduleService.listOfDay(today.plusDays(7), null, coach(me.getId())).size());
        assertTrue(scheduleService.listOfDay(today.plusDays(8), null, coach(me.getId())).isEmpty());

        // 「重复至」早于上课日期 → 拦截
        ScheduleUpsertDTO bad = dto(today, "10:00", null, null, s.getId());
        bad.setRepeatUntil(today.minusDays(1));
        assertThrows(BusinessException.class, () -> scheduleService.create(coach(me.getId()), bad));
    }

    @Test
    void coachCanOnlyScheduleOwnStudents() {
        Coach me = insertCoach("范围甲教练");
        Coach other = insertCoach("范围乙教练");
        Student theirs = insertStudent("乙的学员", 10, other.getId());

        BusinessException ex = assertThrows(BusinessException.class, () -> scheduleService.create(
                coach(me.getId()), dto(LocalDate.now(), "18:00", "19:30", null, theirs.getId())));
        assertEquals(403, ex.getCode());
        assertEquals(0, scheduleMapper.selectCount(null));

        // 归档学员不能排课
        Student archived = insertStudent("归档学员", 10, me.getId());
        studentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Student>()
                .eq(Student::getId, archived.getId()).set(Student::getIsArchived, 1));
        assertThrows(BusinessException.class, () -> scheduleService.create(
                coach(me.getId()), dto(LocalDate.now(), "18:00", "19:30", null, archived.getId())));
    }

    @Test
    void managerMustPickActiveCoachAndValidTimes() {
        Coach me = insertCoach("校验教练");
        Student s = insertStudent("校验学员", 10, me.getId());
        LocalDate today = LocalDate.now();

        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(today, "18:00", "19:30", null, s.getId()))).getMessage().contains("上课教练"));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(today, "19:00", "19:00", me.getId(), s.getId()))).getMessage().contains("晚于开始时间"));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(today, "6pm", null, me.getId(), s.getId()))).getMessage().contains("HH:mm"));

        ScheduleUpsertDTO unknownProject = dto(today, "18:00", null, me.getId(), s.getId());
        unknownProject.setProject("不存在的项目");
        assertThrows(BusinessException.class, () -> scheduleService.create(manager(), unknownProject));

        Coach disabled = insertCoach("停用排课教练");
        coachMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Coach>()
                .eq(Coach::getId, disabled.getId()).set(Coach::getStatus, 0));
        assertTrue(assertThrows(BusinessException.class, () -> scheduleService.create(manager(),
                dto(today, "18:00", null, disabled.getId(), s.getId()))).getMessage().contains("已停用"));

        // 学员角色不能用排课
        assertEquals(403, assertThrows(BusinessException.class, () -> scheduleService.listOfDay(
                today, null, studentUser(s.getId()))).getCode());
    }

    @Test
    void cancelRemovesClassAndRoster() {
        Coach me = insertCoach("取消甲教练");
        Coach other = insertCoach("取消乙教练");
        Student s = insertStudent("取消学员", 10, me.getId());
        LocalDate today = LocalDate.now();
        scheduleService.create(coach(me.getId()), dto(today, "18:00", "19:30", null, s.getId()));
        Long id = scheduleMapper.selectList(null).get(0).getId();

        assertEquals(403, assertThrows(BusinessException.class,
                () -> scheduleService.delete(coach(other.getId()), id)).getCode(), "教练不能取消别人的课");

        scheduleService.delete(coach(me.getId()), id);
        assertEquals(0, scheduleMapper.selectCount(null));
        assertEquals(0, scheduleStudentMapper.selectCount(null));
        assertThrows(BusinessException.class, () -> scheduleService.delete(manager(), id), "重复取消应提示不存在");

        // 管理侧可取消任意课
        scheduleService.create(coach(me.getId()), dto(today, "18:00", "19:30", null, s.getId()));
        scheduleService.delete(manager(), scheduleMapper.selectList(null).get(0).getId());
        assertEquals(0, scheduleMapper.selectCount(null));
    }

    /** 工作台提醒的摘要字段：课程类型、时间、学员数 */
    @Test
    void briefCarriesTypeTimeAndStudentCount() {
        Coach me = insertCoach("摘要教练");
        Student s1 = insertStudent("摘要学员一", 10, me.getId());
        Student s2 = insertStudent("摘要学员二", 10, me.getId());
        LocalDate today = LocalDate.now();
        scheduleService.create(manager(), dto(today, "09:00", "10:30", me.getId(), s1.getId(), s2.getId()));

        DashboardVO.ScheduleBrief b = scheduleService.briefsOf(me.getId(), today).get(0);
        assertEquals("跆拳道", b.getProject());
        assertEquals("09:00", b.getStartTime());
        assertEquals("10:30", b.getEndTime());
        assertEquals(2, b.getStudentCount());
        assertTrue(scheduleService.briefsOf(null, today).isEmpty(), "未关联教练档案时没有课");
    }
}
