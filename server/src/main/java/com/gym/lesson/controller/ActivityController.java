package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ActivityService;
import com.gym.lesson.vo.ActivityConfigVO;
import com.gym.lesson.vo.ActivityVisibleVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 篝火晚会活动页（v2.3.1，限时的活动展示）：可见性人人可读，配置仅超管 */
@RestController
@RequestMapping("/api/v1/activity")
@RequiredArgsConstructor
public class ActivityController {

    private final ActivityService activityService;
    private final Auth auth;

    /** 当前用户对活动是否可见与标题（登录即可读：管理端菜单、学员端入口的显示依据） */
    @GetMapping("/bonfire")
    public Result<ActivityVisibleVO> bonfireVisible() {
        return Result.ok(activityService.visibleFor(auth.current()));
    }

    /** 活动配置（仅超管；超管系统管理-活动配置页用） */
    @GetMapping("/bonfire/config")
    public Result<ActivityConfigVO> bonfireConfig() {
        auth.requireSuper();
        return Result.ok(activityService.config());
    }

    /** 活动配置整表单保存（仅超管） */
    @PutMapping("/bonfire/config")
    public Result<Void> updateBonfireConfig(@Valid @RequestBody ActivityConfigVO dto) {
        LoginUser op = auth.requireSuper();
        activityService.updateConfig(op, dto);
        return Result.ok();
    }
}
