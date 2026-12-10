package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学员与教练的归属关系（v1.4.0，student_coach 表）：一名学员可同时归属多名教练。
 * student.coach_id 保留为「主教练」，由 StudentCoachService 同步维护。
 */
@Data
@TableName("student_coach")
public class StudentCoach {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    /** 所属分馆（v1.5.0，随学员） */
    private Long branchId;
    private Long coachId;
    /** 指派时间：集合里最早的一位是主教练 */
    private LocalDateTime createdAt;
}
