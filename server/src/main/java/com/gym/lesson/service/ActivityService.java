package com.gym.lesson.service;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.entity.SysConfig;
import com.gym.lesson.mapper.SysConfigMapper;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.vo.ActivityConfigVO;
import com.gym.lesson.vo.ActivityVisibleVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 篝火晚会活动页（v2.3.1，限时的活动展示）：配置存 sys_config 三键（无独立表），
 * 由 InitDataRunner 幂等播种默认值（显示 + 标题「篝火晚会」+ 开放超管/分馆长）。
 * 活动结束后超管关掉开关即可整体隐藏，零数据残留。
 */
@Service
@RequiredArgsConstructor
public class ActivityService {

    public static final String DEFAULT_TITLE = "篝火晚会";
    /** 标题长度上限：活动页大标题，太长会换行挤压画面 */
    public static final int MAX_TITLE_LEN = 30;
    /** 可勾选的开放角色全集（保持展示顺序） */
    public static final List<String> ALLOWED_ROLES =
            List.of(RoleConst.SUPER_ADMIN, RoleConst.BRANCH_ADMIN, RoleConst.COACH, RoleConst.STUDENT);
    public static final String DEFAULT_ROLES = RoleConst.SUPER_ADMIN + "," + RoleConst.BRANCH_ADMIN;

    private final SysConfigMapper configMapper;
    private final OperationLogService logService;

    /** 超管读完整配置（缺行时给默认值，兼容未播种的库） */
    public ActivityConfigVO config() {
        ActivityConfigVO vo = new ActivityConfigVO();
        vo.setEnabled("1".equals(strConfig(SysConfig.KEY_ACTIVITY_BONFIRE_ENABLED, "1")));
        vo.setTitle(strConfig(SysConfig.KEY_ACTIVITY_BONFIRE_TITLE, DEFAULT_TITLE));
        vo.setRoles(parseRoles(strConfig(SysConfig.KEY_ACTIVITY_BONFIRE_ROLES, DEFAULT_ROLES)));
        return vo;
    }

    /** 当前用户是否可见（开关开 && 角色在开放名单里）；不可见时不回标题，避免提前泄露活动名 */
    public ActivityVisibleVO visibleFor(LoginUser u) {
        ActivityVisibleVO v = new ActivityVisibleVO();
        boolean visible = config().getEnabled() && parseRoles(
                strConfig(SysConfig.KEY_ACTIVITY_BONFIRE_ROLES, DEFAULT_ROLES)).contains(u.getRole());
        v.setVisible(visible);
        v.setTitle(visible ? strConfig(SysConfig.KEY_ACTIVITY_BONFIRE_TITLE, DEFAULT_TITLE) : null);
        return v;
    }

    /** 超管整表单保存：三项一起 upsert（开关 / 标题 / 开放角色） */
    @Transactional(rollbackFor = Exception.class)
    public void updateConfig(LoginUser op, ActivityConfigVO vo) {
        boolean enabled = Boolean.TRUE.equals(vo.getEnabled());
        String title = vo.getTitle() == null ? "" : vo.getTitle().trim();
        if (title.isEmpty()) {
            title = DEFAULT_TITLE;
        }
        if (title.length() > MAX_TITLE_LEN) {
            throw BusinessException.bad("标题不能超过 " + MAX_TITLE_LEN + " 个字");
        }
        if (vo.getRoles() != null && vo.getRoles().stream().anyMatch(r -> !ALLOWED_ROLES.contains(r))) {
            throw BusinessException.bad("开放角色包含未知角色：" + vo.getRoles());
        }
        Set<String> roles = vo.getRoles() == null ? Set.of()
                : new LinkedHashSet<>(vo.getRoles());
        if (enabled && roles.isEmpty()) {
            throw BusinessException.bad("开放后请至少勾选一个开放角色");
        }
        String rolesStr = String.join(",", roles);

        upsert(SysConfig.KEY_ACTIVITY_BONFIRE_ENABLED, enabled ? "1" : "0", "篝火晚会活动显示开关");
        upsert(SysConfig.KEY_ACTIVITY_BONFIRE_TITLE, title, "篝火晚会活动标题");
        upsert(SysConfig.KEY_ACTIVITY_BONFIRE_ROLES, rolesStr, "篝火晚会开放角色（逗号分隔）");
        logService.record(op, "ACTIVITY_CONFIG_UPDATE", "ACTIVITY_BONFIRE",
                "篝火晚会活动配置更新：显示=" + (enabled ? "开" : "关") + "，标题=" + title + "，开放角色=" + rolesStr);
    }

    /** sys_config upsert：三键在存量库由 InitDataRunner 播种，这里兜底直接建行，不要求先跑迁移 */
    private void upsert(String key, String value, String remark) {
        SysConfig c = configMapper.selectById(key);
        if (c == null) {
            c = new SysConfig();
            c.setConfigKey(key);
            c.setConfigValue(value);
            c.setRemark(remark);
            configMapper.insert(c);
        } else {
            c.setConfigValue(value);
            configMapper.updateById(c);
        }
    }

    private List<String> parseRoles(String raw) {
        return Arrays.stream(raw.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .filter(ALLOWED_ROLES::contains)
                .collect(Collectors.toList());
    }

    private String strConfig(String key, String defaultVal) {
        SysConfig c = configMapper.selectById(key);
        return c == null || c.getConfigValue() == null || c.getConfigValue().isBlank()
                ? defaultVal : c.getConfigValue().trim();
    }
}
