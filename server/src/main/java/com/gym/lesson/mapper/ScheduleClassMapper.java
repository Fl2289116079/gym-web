package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gym.lesson.entity.ScheduleClass;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 班级表访问（查询条件简单，统一在 Service 里用 LambdaQueryWrapper 拼装） */
public interface ScheduleClassMapper extends BaseMapper<ScheduleClass> {

    /** 事务内行锁读取班级：约课 / 请假 / 候补补进按班级串行，防止两人同时抢最后一个名额 */
    @Select("""
            SELECT id, branch_id, coach_id, project, weekday, start_time, end_time, capacity, status,
                   valid_from, valid_until, remark, operator_id, created_at, updated_at
            FROM schedule_class WHERE id = #{id} FOR UPDATE
            """)
    ScheduleClass selectByIdForUpdate(@Param("id") Long id);
}
