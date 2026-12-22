package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 站内通知（v1.5.0）：教练端收请假与新约课，学员端收候补补进、自动签到结果 */
@Data
@TableName("notification")
public class Notification {

    /** 学员请假（发教练） */
    public static final String TYPE_LEAVE = "LEAVE";
    /** 新约课 / 候补（发教练） */
    public static final String TYPE_BOOKING = "BOOKING";
    /** 取消约课（发教练） */
    public static final String TYPE_BOOKING_CANCEL = "BOOKING_CANCEL";
    /** 候补成功（发学员） */
    public static final String TYPE_WAITLIST_OK = "WAITLIST_OK";
    /** 下课后已自动签到（发学员） */
    public static final String TYPE_AUTO_SIGNED = "AUTO_SIGNED";
    /** 下课后未能自动签到（发学员与教练） */
    public static final String TYPE_AUTO_SIGN_FAILED = "AUTO_SIGN_FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    /** 接收人账号（sys_user.id） */
    private Long userId;
    private String type;
    private String title;
    private String content;
    /** 点击跳转的页面路径 */
    private String link;
    private Integer isRead;
    private LocalDateTime createdAt;

    public boolean isReadFlag() {
        return isRead != null && isRead == 1;
    }
}
