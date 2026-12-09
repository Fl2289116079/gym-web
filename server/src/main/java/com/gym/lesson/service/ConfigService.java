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
 * 参数配置（PRD FR-14）：预警阈值（默认课时 3 / 临到期 7 天）、每日上课积分（v1.4.0 起可配置，默认 300）
 * 可在线调整。数据量极小，直查不缓存（沿用单机版实时计算语义）。
 */
@Service
@RequiredArgsConstructor
public class ConfigService {

    /** 每日上课积分的默认额度（v1.4.0 之前是代码里的固定值，现改为配置项 DAILY_POINT_REWARD） */
    public static final int DEFAULT_DAILY_POINT_REWARD = 300;
    /** 每日上课积分上限：防手滑多输几位 */
    public static final int MAX_DAILY_POINT_REWARD = 100000;

    private final SysConfigMapper configMapper;
    private final OperationLogService logService;

    public int lowLessonThreshold() {
        return intConfig(SysConfig.KEY_LOW_LESSON_THRESHOLD, 3);
    }

    public int nearExpireDays() {
        return intConfig(SysConfig.KEY_NEAR_EXPIRE_DAYS, 7);
    }

    /**
     * 每日上课积分：每名学员每个自然日首次签到消课获得的积分。0 表示不发。
     * 配置缺失或不是数字时取默认值，超出上限按上限截断——积分发放在消课事务里，不能因为它报错让整批消课失败。
     */
    public int dailyPointReward() {
        int v = intConfig(SysConfig.KEY_DAILY_POINT_REWARD, DEFAULT_DAILY_POINT_REWARD);
        return v < 0 ? DEFAULT_DAILY_POINT_REWARD : Math.min(v, MAX_DAILY_POINT_REWARD);
    }

    /** 前端阈值表单用聚合对象（与 GET /configs 响应对齐） */
    public ConfigVO aggregate() {
        ConfigVO vo = new ConfigVO();
        vo.setLowLessonThreshold(lowLessonThreshold());
        vo.setNearExpireDays(nearExpireDays());
        vo.setDailyPointReward(dailyPointReward());
        return vo;
    }

    /** 前端整表单提交：一次更新两条阈值配置与每日上课积分（没传的项不动） */
    public void updateAll(LoginUser op, ConfigVO vo) {
        if (vo.getLowLessonThreshold() != null) {
            update(op, SysConfig.KEY_LOW_LESSON_THRESHOLD, String.valueOf(vo.getLowLessonThreshold()));
        }
        if (vo.getNearExpireDays() != null) {
            update(op, SysConfig.KEY_NEAR_EXPIRE_DAYS, String.valueOf(vo.getNearExpireDays()));
        }
        if (vo.getDailyPointReward() != null) {
            update(op, SysConfig.KEY_DAILY_POINT_REWARD, String.valueOf(vo.getDailyPointReward()));
        }
    }

    public void update(LoginUser op, String key, String value) {
        int v;
        try {
            v = Integer.parseInt(value.trim());
        } catch (Exception e) {
            throw BusinessException.bad("配置值必须是整数");
        }
        // 两条阈值是天数/课时数，365 封顶；每日积分是积分数，上限另算
        int max = SysConfig.KEY_DAILY_POINT_REWARD.equals(key) ? MAX_DAILY_POINT_REWARD : 365;
        if (v < 0 || v > max) {
            throw BusinessException.bad("配置值范围 0–" + max);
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
