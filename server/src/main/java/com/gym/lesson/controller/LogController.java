package com.gym.lesson.controller;

import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.LogQueryDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.service.OperationLogService;
import com.gym.lesson.vo.OperationLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 操作日志查询（PRD FR-14）：v1.2.0 起仅超级管理员可查（分馆长菜单同步移除） */
@RestController
@RequestMapping("/api/v1/logs")
@RequiredArgsConstructor
public class LogController {

    private final OperationLogService logService;
    private final Auth auth;

    @GetMapping
    public Result<PageResult<OperationLogVO>> page(LogQueryDTO query) {
        auth.requireSuper();
        return Result.ok(logService.page(query));
    }
}
