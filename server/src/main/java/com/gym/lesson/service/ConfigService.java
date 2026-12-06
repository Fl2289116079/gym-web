package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.entity.SysConfig;
import com.gym.lesson.mapper.SysConfigMapper;
import com.gym.lesson.vo.ConfigVO;
import com.gym.lesson.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 参数配置（PRD FR-14）：预警阈值（默认课时 3 / 临到期 7 天）可在线调整。
 * 数据量极小，直查不缓存（沿用单机版实时计算语义）。
 */
@Service
@RequiredArgsConstructor
public class ConfigService {

    private final SysConfigMapper configMapper;
    private final OperationLogService logService;

    public int lowLessonThreshold() {
        return intConfig(SysConfig.KEY_LOW_LESSON_THRESHOLD, 3);
    }

    public int nearExpireDays() {
        return intConfig(SysConfig.KEY_NEAR_EXPIRE_DAYS, 7);
    }

    /** 前端阈值表单用聚合对象（与 GET /configs 响应对齐） */
    public ConfigVO aggregate() {
        ConfigVO vo = new ConfigVO();
        vo.setLowLessonThreshold(lowLessonThreshold());
        vo.setNearExpireDays(nearExpireDays());
        return vo;
    }

    /** 前端整表单提交：一次更新两条阈值配置 */
    public void updateAll(LoginUser op, ConfigVO vo) {
        if (vo.getLowLessonThreshold() != null) {
            update(op, SysConfig.KEY_LOW_LESSON_THRESHOLD, String.valueOf(vo.getLowLessonThreshold()));
        }
        if (vo.getNearExpireDays() != null) {
            update(op, SysConfig.KEY_NEAR_EXPIRE_DAYS, String.valueOf(vo.getNearExpireDays()));
        }
    }

    public void update(LoginUser op, String key, String value) {
        int v;
        try {
            v = Integer.parseInt(value.trim());
        } catch (Exception e) {
            throw BusinessException.bad("配置值必须是整数");
        }
        if (v < 0 || v > 365) {
            throw BusinessException.bad("配置值范围 0–365");
        }
        SysConfig c = configMapper.selectById(key);
        if (c == null) {
            throw BusinessException.bad("配置项不存在：" + key);
        }
        c.setConfigValue(String.valueOf(v));
        configMapper.updateById(c);
        logService.record(op, "CONFIG_UPDATE", key, key + " = " + v);
    }

    private int intConfig(String key, int defaultVal) {
        SysConfig c = configMapper.selectById(key);
        if (c == null) return defaultVal;
        try {
            return Integer.parseInt(c.getConfigValue().trim());
        } catch (Exception e) {
            return defaultVal;
        }
    }
}
