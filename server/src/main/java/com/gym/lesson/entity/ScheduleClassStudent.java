package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 班级的固定学员（class_id + student_id 唯一）。createdAt 是加入时间：
 * 下课后才加入的学员不算那节课的课次，所以不能用「日期」精度。
 */
@Data
@TableName("schedule_class_student")
public class ScheduleClassStudent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    private Long classId;
    private Long studentId;
    private LocalDateTime createdAt;
}
