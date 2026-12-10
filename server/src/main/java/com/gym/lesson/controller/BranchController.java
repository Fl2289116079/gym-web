package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.security.Auth;
import com.gym.lesson.service.BranchService;
import com.gym.lesson.vo.BranchVO;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 分馆（v1.5.0）：任何登录用户可读启用中的分馆；增改仅超管 */
@RestController
@RequestMapping("/api/v1/branches")
@RequiredArgsConstructor
public class BranchController {

    private final BranchService branchService;
    private final Auth auth;

    @GetMapping
    public Result<List<BranchVO>> list() {
        return Result.ok(branchService.list(auth.current()));
    }

    @PostMapping
    public Result<BranchVO> create(@RequestBody BranchDTO dto) {
        return Result.ok(branchService.create(auth.requireSuper(), dto.getName()));
    }

    @PutMapping("/{id}")
    public Result<BranchVO> update(@PathVariable Long id, @RequestBody BranchDTO dto) {
        return Result.ok(branchService.update(auth.requireSuper(), id, dto.getName(), dto.getStatus()));
    }

    @Data
    public static class BranchDTO {
        private String name;
        /** 1 启用 0 停用；不传不改 */
        private Integer status;
    }
}
