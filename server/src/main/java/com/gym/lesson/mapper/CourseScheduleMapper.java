package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gym.lesson.entity.CourseSchedule;
import com.gym.lesson.vo.ScheduleSlotVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/** 排课表访问（查询条件简单，统一在 Service 里用 LambdaQueryWrapper 拼装） */
public interface CourseScheduleMapper extends BaseMapper<CourseSchedule> {

    /**
     * 某日期段内的全部排课及其上课学员（v1.4.0：消课记录导出里匹配每条记录当天的排课起止时间）。
     * 按日期段取而不是按学员 IN：一次导出可能涉及全馆学员，日期段同样能限定范围且不用拼长 IN 列表。
     */
    @Select("""
            SELECT cs.id AS schedule_id, css.student_id, cs.lesson_date, cs.start_time, cs.end_time
            FROM course_schedule cs
            JOIN course_schedule_student css ON css.schedule_id = cs.id
            WHERE cs.lesson_date >= #{start} AND cs.lesson_date <= #{end}
            ORDER BY cs.start_time, cs.id
            """)
    List<ScheduleSlotVO> slotsBetween(@Param("start") LocalDate start, @Param("end") LocalDate end);
}
