package com.gym.lesson.controller;

import com.gym.lesson.common.PageParam;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.PointPresetDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.PointPresetService;
import com.gym.lesson.service.PointService;
import com.gym.lesson.vo.PointPresetVO;
import com.gym.lesson.vo.PointStudentVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 积分栏目（PRD 4.13 FR-15，v1.2.0 新增独立菜单）：在册学员按姓名排序、可按姓名检索，带积分余额。
 * v1.3.0 新增积分自定义快捷设置（/presets）。增减与流水仍走 /students/{id}/points/*。
 */
@RestController
@RequestMapping("/api/v1/points")
@RequiredArgsConstructor
public class PointController {

    private final PointService pointService;
    private final PointPresetService presetService;
    private final Auth auth;

    @GetMapping("/students")
    public Result<PageResult<PointStudentVO>> students(@RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) Long branchId,
                                                       PageParam query) {
        LoginUser op = auth.current();
        return Result.ok(pointService.pageStudents(keyword, branchId, query, op));
    }

    /** 积分快捷设置列表（教练 / 分馆长 / 超管可用） */
    @GetMapping("/presets")
    public Result<List<PointPresetVO>> presets() {
        return Result.ok(presetService.list(auth.current()));
    }

    @PostMapping("/presets")
    public Result<PointPresetVO> createPreset(@Valid @RequestBody PointPresetDTO dto) {
        return Result.ok(presetService.create(auth.current(), dto));
    }

    @PutMapping("/presets/{id}")
    public Result<PointPresetVO> updatePreset(@PathVariable Long id, @Valid @RequestBody PointPresetDTO dto) {
        return Result.ok(presetService.update(auth.current(), id, dto));
    }

    @DeleteMapping("/presets/{id}")
    public Result<Void> deletePreset(@PathVariable Long id) {
        presetService.delete(auth.current(), id);
        return Result.ok();
    }
}
