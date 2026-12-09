package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gym.lesson.entity.CourseSchedule;

/** 排课表访问（查询条件简单，统一在 Service 里用 LambdaQueryWrapper 拼装） */
public interface CourseScheduleMapper extends BaseMapper<CourseSchedule> {
}
