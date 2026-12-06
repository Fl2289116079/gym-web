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
 * 分馆、字典（10 项目 + 2 课时类型）、阈值配置、初始账号。
 *
 * 初始账号（生产环境务必用环境变量覆盖并首登改密）：
 * - 超级管理员：GYM_SUPER_USERNAME（默认 13800000000）/ GYM_SUPER_PASSWORD（默认 admin123）
 * - 演示分管长：GYM_ADMIN_USERNAME（默认 13900000000）/ GYM_ADMIN_PASSWORD（默认 admin123）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InitDataRunner implements ApplicationRunner {

    private final GymBranchMapper branchMapper;
    private final DictItemMapper dictMapper;
    private final SysConfigMapper configMapper;
    private final SysUserMapper userMapper;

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
        log.info("初始数据校验完成（幂等）");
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
            String[] projects = {"跆拳道", "跳绳", "中考体育", "体适能", "篮球",
                    "足球", "羽毛球", "舞蹈", "美术", "音乐"};
            List<DictItem> items = new java.util.ArrayList<>();
            for (int i = 0; i < projects.length; i++) {
                items.add(dictItem(DictItem.TYPE_PROJECT, projects[i], i + 1));
            }
            items.add(dictItem(DictItem.TYPE_LESSON_TYPE, "1小时/次", 1));
            items.add(dictItem(DictItem.TYPE_LESSON_TYPE, "1.5小时/次", 2));
            items.forEach(dictMapper::insert);
            log.info("已写入初始字典（10 项目 + 2 课时类型）");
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
            insertUser(adminUsername, adminPassword, "演示分管长", RoleConst.BRANCH_ADMIN);
            log.warn("已创建演示分管长账号 {}（生产环境请通过环境变量覆盖并立即改密/停用）", adminUsername);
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
        u.setMustChangePwd(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
    }
}
