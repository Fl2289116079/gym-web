package com.gym.lesson.controller;

import com.gym.lesson.common.PageParam;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.NotificationService;
import com.gym.lesson.vo.NotificationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 站内通知（v1.5.0）：只看得到发给自己的通知 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final Auth auth;

    @GetMapping
    public Result<PageResult<NotificationVO>> page(PageParam query) {
        return Result.ok(notificationService.page(auth.current(), query));
    }

    @GetMapping("/unread-count")
    public Result<Long> unreadCount() {
        return Result.ok(notificationService.unreadCount(auth.current()));
    }

    /** 全部标为已读 */
    @PutMapping("/read")
    public Result<Void> markAllRead() {
        notificationService.markAllRead(auth.current());
        return Result.ok();
    }
}
