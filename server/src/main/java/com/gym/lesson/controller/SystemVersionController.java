package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.RollbackDTO;
import com.gym.lesson.dto.SnapshotCreateDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.SystemVersionService;
import com.gym.lesson.vo.RollbackResultVO;
import com.gym.lesson.vo.SnapshotOverviewVO;
import com.gym.lesson.vo.SnapshotVO;
import com.gym.lesson.vo.VersionLogVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 超管更新日志查看与版本数据存档/回档（v1.3.0，仅 SUPER_ADMIN 可访问） */
@RestController
@RequestMapping("/api/v1/system")
@RequiredArgsConstructor
public class SystemVersionController {

    private final SystemVersionService versionService;
    private final Auth auth;

    /** 系统更新日志列表 */
    @GetMapping("/changelog")
    public Result<List<VersionLogVO>> changelog() {
        LoginUser op = auth.requireSuper();
        return Result.ok(versionService.changelog(op));
    }

    /** 数据版本快照列表与回档开关状态（最多保留 3 个版本） */
    @GetMapping("/snapshots")
    public Result<SnapshotOverviewVO> snapshots() {
        LoginUser op = auth.requireSuper();
        return Result.ok(versionService.snapshotOverview(op));
    }

    /** 手工创建数据版本存档（超出 3 个自动清理最早版本） */
    @PostMapping("/snapshots")
    public Result<SnapshotVO> createSnapshot(@Valid @RequestBody(required = false) SnapshotCreateDTO dto) {
        LoginUser op = auth.requireSuper();
        return Result.ok(versionService.createManualSnapshot(op, dto));
    }

    /** 回档到指定数据版本（须先在服务端开启 gym.rollback-enabled=true，并校验超管密码） */
    @PostMapping("/snapshots/{id}/rollback")
    public Result<RollbackResultVO> rollback(@PathVariable Long id, @Valid @RequestBody RollbackDTO dto) {
        LoginUser op = auth.requireSuper();
        return Result.ok(versionService.rollback(op, id, dto));
    }
}
