package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gym.lesson.entity.Student;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;

/**
 * 学员表访问。含消课并发安全的两条关键 SQL：
 * 1) selectByIdForUpdate：事务内行锁读取，保证 before/after 快照精确；
 * 2) decrementLesson：条件更新（lesson_count > 0），数据库层兜底防超扣。
 */
public interface StudentMapper extends BaseMapper<Student> {

    @Select("""
            SELECT id, branch_id, name, birth_date, parent_phone, account_phone, project,
                   lesson_count, point_count, last_point_reward_date, expire_date, lesson_type,
                   registration_price, coach_id, remark, is_archived, created_at, updated_at
            FROM student WHERE id = #{id} FOR UPDATE
            """)
    Student selectByIdForUpdate(@Param("id") Long id);

    @Update("UPDATE student SET lesson_count = lesson_count - 1, "
            + "updated_at = NOW() WHERE id = #{id} AND lesson_count > 0")
    int decrementLesson(@Param("id") Long id);

    /** 增加积分余额（须在行锁内调用；delta 由服务层保证为正整数，PRD FR-15） */
    @Update("UPDATE student SET point_count = point_count + #{delta}, "
            + "updated_at = NOW() WHERE id = #{id}")
    int addPointCount(@Param("id") Long id, @Param("delta") int delta);

    /** 发放每日上课积分：加分与登记发放日写在同一条语句里，发放日即「当日已发放」标记 */
    @Update("UPDATE student SET point_count = point_count + #{delta}, "
            + "last_point_reward_date = #{date}, updated_at = NOW() WHERE id = #{id}")
    int awardDailyPoints(@Param("id") Long id, @Param("delta") int delta,
                         @Param("date") LocalDate date);
}
