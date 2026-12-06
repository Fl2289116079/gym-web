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

    /** 阈值配置聚合（前端表单直用：{ lowLessonThreshold, nearExpireDays }） */
    @GetMapping
    public Result<ConfigVO> get() {
        auth.requireManager();
        return Result.ok(configService.aggregate());
    }

    /** 整表单更新两条阈值配置 */
    @PutMapping
    public Result<Void> update(@Valid @RequestBody ConfigVO dto) {
        LoginUser op = auth.requireManager();
        configService.updateAll(op, dto);
        return Result.ok();
    }
}
