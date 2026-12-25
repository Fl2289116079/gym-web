package com.gym.lesson.vo;

import lombok.Data;

import java.util.List;

/** 篝火晚会活动配置（v2.3.1，超管专属表单）：显示开关 / 开放角色 / 晚会标题 */
@Data
public class ActivityConfigVO {

    /** 是否显示活动（false = 全员隐藏） */
    private Boolean enabled;

    /** 晚会标题（活动页全屏展示的大标题） */
    private String title;

    /** 开放角色（SUPER_ADMIN / BRANCH_ADMIN / COACH / STUDENT 的子集） */
    private List<String> roles;
}
