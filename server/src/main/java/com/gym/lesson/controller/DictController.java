package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.DictUpsertDTO;
import com.gym.lesson.entity.DictItem;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.DictService;
import com.gym.lesson.vo.DictItemVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 字典管理（PRD FR-14） */
@RestController
@RequestMapping("/api/v1/dict")
@RequiredArgsConstructor
public class DictController {

    private final DictService dictService;
    private final Auth auth;

    /** 按类型列出字典项（PROJECT / LESSON_TYPE）；includeDisabled=true 时连已停用项一起返回（字典管理页用） */
    @GetMapping
    public Result<List<DictItemVO>> list(@RequestParam String dictType,
                                         @RequestParam(defaultValue = "false") boolean includeDisabled) {
        if (!DictItem.TYPE_PROJECT.equals(dictType)
                && !DictItem.TYPE_LESSON_TYPE.equals(dictType)) {
            return Result.bad("不支持的字典类型：" + dictType);
        }
        return Result.ok(dictService.list(dictType, includeDisabled));
    }

    @PostMapping
    public Result<Void> add(@Valid @RequestBody DictUpsertDTO dto) {
        LoginUser op = auth.requireManager();
        dictService.add(op, dto.getDictType(), dto.getLabel(), dto.getSort());
        return Result.ok();
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody DictUpsertDTO dto) {
        LoginUser op = auth.requireManager();
        dictService.update(op, id, dto.getLabel(), dto.getSort(), dto.getStatus());
        return Result.ok();
    }
}
