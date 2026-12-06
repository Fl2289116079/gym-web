package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 课堂签到会话（M2 扫码签到用，表结构随 M0 落库） */
@Data
@TableName("lesson_session")
public class LessonSession {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 二维码令牌 */
    private String token;
    private Long coachId;
    private String project;
    /** 会话有效期 */
    private LocalDateTime expireAt;
    /** 1 进行中 0 已结束 */
    private Integer status;
    private LocalDateTime createdAt;
}
