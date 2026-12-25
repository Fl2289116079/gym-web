package com.gym.lesson.runner;

import cn.dev33.satoken.secure.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.entity.DictItem;
import com.gym.lesson.entity.GymBranch;
import com.gym.lesson.entity.SysConfig;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.DictItemMapper;
import com.gym.lesson.mapper.GymBranchMapper;
import com.gym.lesson.mapper.SysConfigMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ActivityService;
import com.gym.lesson.service.ConfigService;
import com.gym.lesson.service.SysUserService;
import com.gym.lesson.service.SystemVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 首次启动初始化（幂等，重复启动不重复写入）：
 * 分馆、字典（4 项目 + 2 课时类型）、阈值配置、初始账号。
 *
 * 初始账号（生产环境务必用环境变量覆盖默认值；系统不强制改密，移交时请提醒馆方登录后尽快修改）：
 * - 超级管理员：GYM_SUPER_USERNAME（默认 13800000000）/ GYM_SUPER_PASSWORD（默认 admin123）
 * - 演示分馆长：GYM_ADMIN_USERNAME（默认 13900000000）/ GYM_ADMIN_PASSWORD（默认 admin123）
 * 超管与分馆长账号保持手机号登录、密码不变更（v1.2.0 仅学员账号改为姓名登录、统一密码 123）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InitDataRunner implements ApplicationRunner {

    /** 学习项目初始项（v1.2.0 起：跆拳道、跆拳道私教、空手道、空手道私教；已建库由 V5 脚本同步） */
    static final String[] PROJECTS = {"跆拳道", "跆拳道私教", "空手道", "空手道私教"};

    private final GymBranchMapper branchMapper;
    private final DictItemMapper dictMapper;
    private final SysConfigMapper configMapper;
    private final SysUserMapper userMapper;
    private final SysUserService userService;
    private final SystemVersionService systemVersionService;

    @Value("${gym.super-username:13800000000}")
    private String superUsername;

    @Value("${gym.super-password:admin123}")
    private String superPassword;

    @Value("${gym.admin-username:13900000000}")
    private String adminUsername;

    @Value("${gym.admin-password:admin123}")
    private String adminPassword;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) {
        initBranch();
        initDict();
        initConfig();
        initSuperAdmin();
        initBranchAdmin();
        alignStudentAccounts();
        ensureBranchAdminCoachProfiles();
        systemVersionService.ensureVersionSnapshot();
        log.info("初始数据校验完成（幂等）");
    }

    /**
     * v1.7.1 分馆长兼任教练（PRD 3.3 规则 8）：存量分馆长账号启动时幂等补建并绑定教练档案，
     * 升级部署无需单独跑数据脚本；新建账号已在 createBranchAdmin 里同步建档。
     */
    private void ensureBranchAdminCoachProfiles() {
        List<SysUser> admins = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.BRANCH_ADMIN)
                .eq(SysUser::getIsDeleted, 0));
        int bound = 0;
        for (SysUser u : admins) {
            if (u.getCoachId() == null) {
                userService.bindBranchAdminCoachProfile(u);
                bound++;
            }
        }
        if (bound > 0) {
            log.info("已为 {} 个分馆长账号自动绑定教练档案（兼任教练）", bound);
        }
    }

    /**
     * v1.2.0 学员账号规则切换（登录名=姓名、密码 123）：首次以新版启动时把存量学员对齐一次。
     * 用 sys_config 标记保证只执行一次——之后学员自行改过的密码不能在下次重启时被重置。
     */
    private void alignStudentAccounts() {
        if (configMapper.selectById(SysUserService.KEY_STUDENT_ACCOUNT_RULE_ALIGNED) != null) {
            return;
        }
        int aligned = userService.alignStudentAccountsToNameRule();
        insertConfig(SysUserService.KEY_STUDENT_ACCOUNT_RULE_ALIGNED, "1",
                "v1.2.0 学员账号规则（登录名=姓名、密码 123）的存量对齐已完成");
        log.info("学员账号已按新规则对齐（登录名=姓名、密码 123），本次处理 {} 个账号", aligned);
    }

    private void initBranch() {
        if (branchMapper.selectCount(null) == 0) {
            GymBranch b = new GymBranch();
            b.setId(1L);
            b.setName("默认总馆");
            b.setStatus(1);
            branchMapper.insert(b);
            log.info("已创建默认分馆：默认总馆");
        }
    }

    private void initDict() {
        if (dictMapper.selectCount(new LambdaQueryWrapper<DictItem>()
                .eq(DictItem::getDictType, DictItem.TYPE_PROJECT)) == 0) {
            String[] projects = PROJECTS;
            List<DictItem> items = new java.util.ArrayList<>();
            for (int i = 0; i < projects.length; i++) {
                items.add(dictItem(DictItem.TYPE_PROJECT, projects[i], i + 1));
            }
            items.add(dictItem(DictItem.TYPE_LESSON_TYPE, "1小时/次", 1));
            items.add(dictItem(DictItem.TYPE_LESSON_TYPE, "1.5小时/次", 2));
            items.add(dictItem(DictItem.TYPE_LESSON_TYPE, "2小时/次", 3));
            items.forEach(dictMapper::insert);
            log.info("已写入初始字典（{} 项目 + 3 课时类型）", projects.length);
        }
    }

    private DictItem dictItem(String type, String label, int sort) {
        DictItem d = new DictItem();
        d.setDictType(type);
        d.setLabel(label);
        d.setSort(sort);
        d.setStatus(1);
        return d;
    }

    private void initConfig() {
        if (configMapper.selectById(SysConfig.KEY_LOW_LESSON_THRESHOLD) == null) {
            insertConfig(SysConfig.KEY_LOW_LESSON_THRESHOLD, "3", "课时预警阈值");
        }
        if (configMapper.selectById(SysConfig.KEY_NEAR_EXPIRE_DAYS) == null) {
            insertConfig(SysConfig.KEY_NEAR_EXPIRE_DAYS, "7", "临到期预警天数");
        }
        // 每日上课积分（v1.4.0 起可配置）：已建库由 V7 脚本写入，这里兜底新装与测试库
        if (configMapper.selectById(SysConfig.KEY_DAILY_POINT_REWARD) == null) {
            insertConfig(SysConfig.KEY_DAILY_POINT_REWARD, String.valueOf(ConfigService.DEFAULT_DAILY_POINT_REWARD),
                    "每日上课积分（每名学员每自然日首次签到消课获得的积分）");
        }
        // 篝火晚会活动（v2.3.1 起限时的活动展示）：默认显示、开放超管/分馆长；活动结束超管在「活动配置」里关闭
        if (configMapper.selectById(SysConfig.KEY_ACTIVITY_BONFIRE_ENABLED) == null) {
            insertConfig(SysConfig.KEY_ACTIVITY_BONFIRE_ENABLED, "1", "篝火晚会活动显示开关");
        }
        if (configMapper.selectById(SysConfig.KEY_ACTIVITY_BONFIRE_TITLE) == null) {
            insertConfig(SysConfig.KEY_ACTIVITY_BONFIRE_TITLE, ActivityService.DEFAULT_TITLE, "篝火晚会活动标题");
        }
        if (configMapper.selectById(SysConfig.KEY_ACTIVITY_BONFIRE_ROLES) == null) {
            insertConfig(SysConfig.KEY_ACTIVITY_BONFIRE_ROLES, ActivityService.DEFAULT_ROLES, "篝火晚会开放角色（逗号分隔）");
        }
    }

    private void insertConfig(String key, String value, String remark) {
        SysConfig c = new SysConfig();
        c.setConfigKey(key);
        c.setConfigValue(value);
        c.setRemark(remark);
        configMapper.insert(c);
    }

    private void initSuperAdmin() {
        if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.SUPER_ADMIN)) == 0) {
            insertUser(superUsername, superPassword, "超级管理员", RoleConst.SUPER_ADMIN);
            log.warn("已创建超级管理员账号 {}（密码为环境变量/默认值，请首次登录后立即修改密码）", superUsername);
        }
    }

    private void initBranchAdmin() {
        if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.BRANCH_ADMIN)) == 0) {
            insertUser(adminUsername, adminPassword, "演示分馆长", RoleConst.BRANCH_ADMIN);
            log.warn("已创建演示分馆长账号 {}（生产环境请通过环境变量覆盖并立即改密/停用）", adminUsername);
        }
    }

    private void insertUser(String username, String password, String realName, String role) {
        SysUser u = new SysUser();
        u.setUsername(username);
        u.setPassword(BCrypt.hashpw(password, BCrypt.gensalt()));
        u.setRealName(realName);
        u.setRole(role);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
    }
}
