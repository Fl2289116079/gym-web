package com.gym.lesson.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gym.lesson.entity.Student;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 学员表访问。含消课并发安全的两条关键 SQL：
 * 1) selectByIdForUpdate：事务内行锁读取，保证 before/after 快照精确；
 * 2) decrementLesson：条件更新（lesson_count > 0），数据库层兜底防超扣。
 */
public interface StudentMapper extends BaseMapper<Student> {

    @Select("""
            SELECT id, branch_id, name, birth_date, parent_phone, account_phone, project,
                   lesson_count, expire_date, lesson_type, registration_price, coach_id,
                   remark, is_archived, created_at, updated_at
            FROM student WHERE id = #{id} FOR UPDATE
            """)
    Student selectByIdForUpdate(@Param("id") Long id);

    @Update("UPDATE student SET lesson_count = lesson_count - 1, "
            + "updated_at = NOW() WHERE id = #{id} AND lesson_count > 0")
    int decrementLesson(@Param("id") Long id);
}
