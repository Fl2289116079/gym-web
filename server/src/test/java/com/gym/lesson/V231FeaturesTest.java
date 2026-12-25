package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ActivityService;
import com.gym.lesson.vo.ActivityConfigVO;
import com.gym.lesson.vo.ActivityVisibleVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v2.3.1（PRD 4.17）篝火晚会活动配置：
 * ① 默认值（无配置行时）= 显示、标题「篝火晚会」、开放超管/分馆长；
 * ② 可见性按角色过滤，开关关闭后对所有人隐藏且不回标题；
 * ③ 配置保存走 sys_config upsert（存量库无行也能建行）；
 * ④ 校验：开放时角色必填、角色必须在白名单内、标题长度上限。
 */
class V231FeaturesTest extends ServiceTestBase {

    @Autowired
    private ActivityService activityService;

    private LoginUser user(String role) {
        LoginUser u = new LoginUser();
        u.setId(1L);
        u.setRole(role);
        return u;
    }

    private ActivityConfigVO configOf(boolean enabled, String title, List<String> roles) {
        ActivityConfigVO vo = new ActivityConfigVO();
        vo.setEnabled(enabled);
        vo.setTitle(title);
        vo.setRoles(roles);
        return vo;
    }

    @Test
    void defaultVisibleToManagersOnly() {
        // 库里没有活动配置行时走代码默认值：超管/分馆长可见，教练/学员不可见
        assertTrue(activityService.config().getEnabled());
        assertEquals(ActivityService.DEFAULT_TITLE, activityService.config().getTitle());
        assertTrue(activityService.visibleFor(user(RoleConst.SUPER_ADMIN)).getVisible());
        assertTrue(activityService.visibleFor(user(RoleConst.BRANCH_ADMIN)).getVisible());
        assertFalse(activityService.visibleFor(user(RoleConst.COACH)).getVisible());
        assertFalse(activityService.visibleFor(user(RoleConst.STUDENT)).getVisible());
        // 不可见时不回标题，避免提前泄露活动名
        assertNull(activityService.visibleFor(user(RoleConst.COACH)).getTitle());
    }

    @Test
    void updateThenVisibilityFollowsConfig() {
        LoginUser op = user(RoleConst.SUPER_ADMIN);
        // 开放给教练：教练可见
        activityService.updateConfig(op, configOf(true, "年会篝火之夜", List.of(RoleConst.COACH)));
        ActivityVisibleVO v = activityService.visibleFor(user(RoleConst.COACH));
        assertTrue(v.getVisible());
        assertEquals("年会篝火之夜", v.getTitle());
        assertFalse(activityService.visibleFor(user(RoleConst.SUPER_ADMIN)).getVisible());

        // 关闭开关：对已开放角色也隐藏
        activityService.updateConfig(op, configOf(false, "年会篝火之夜", List.of(RoleConst.COACH)));
        assertFalse(activityService.visibleFor(user(RoleConst.COACH)).getVisible());
        assertNull(activityService.visibleFor(user(RoleConst.COACH)).getTitle());
    }

    @Test
    void updateValidation() {
        LoginUser op = user(RoleConst.SUPER_ADMIN);
        // 开着但一个角色都不勾 → 拒绝
        assertThrows(BusinessException.class,
                () -> activityService.updateConfig(op, configOf(true, "篝火晚会", List.of())));
        // 白名单外角色 → 拒绝
        assertThrows(BusinessException.class,
                () -> activityService.updateConfig(op, configOf(true, "篝火晚会", List.of("HACKER"))));
        // 标题超长 → 拒绝
        assertThrows(BusinessException.class,
                () -> activityService.updateConfig(op, configOf(true, "字".repeat(ActivityService.MAX_TITLE_LEN + 1),
                        List.of(RoleConst.BRANCH_ADMIN))));
    }
}
