package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.ConfigUpsertDTO;
import com.gym.lesson.entity.SysConfig;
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

import java.util.List;

/** 阈值等参数配置（PRD FR-14） */
@RestController
@RequestMapping("/api/v1/configs")
@RequiredArgsConstructor
public class ConfigController {

    private final ConfigService configService;
    private final Auth auth;

    @GetMapping
    public Result<List<SysConfig>> list() {
        auth.requireManager();
        return Result.ok(configService.list());
    }

    @PutMapping
    public Result<Void> update(@Valid @RequestBody ConfigUpsertDTO dto) {
        LoginUser op = auth.requireManager();
        configService.update(op, dto.getConfigKey(), dto.getConfigValue());
        return Result.ok();
    }
}
