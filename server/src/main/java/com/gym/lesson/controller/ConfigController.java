package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.vo.ConfigVO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 阈值等参数配置（PRD FR-14） */
@RestController
@RequestMapping("/api/v1/configs")
@RequiredArgsConstructor
public class ConfigController {

    private final ConfigService configService;
    private final Auth auth;

    /**
     * 阈值配置聚合（{ lowLessonThreshold, nearExpireDays }）。
     * 任何已登录角色都可读：教练、学员的页面预警同样要按当前阈值计算（阈值改动须同步到全部子账号），
     * 只有修改才限管理侧。
     */
    @GetMapping
    public Result<ConfigVO> get() {
        auth.current();
        return Result.ok(configService.aggregate());
    }

    /** 整表单更新两条阈值配置（仅分馆长/超管） */
    @PutMapping
    public Result<Void> update(@Valid @RequestBody ConfigVO dto) {
        LoginUser op = auth.requireManager();
        configService.updateAll(op, dto);
        return Result.ok();
    }
}
