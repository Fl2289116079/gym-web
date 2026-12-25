package com.gym.lesson.vo;

import lombok.Data;

/** 篝火晚会活动对当前登录用户是否可见（v2.3.1）：菜单/入口的显示依据，页面路由处前端再校验一次 */
@Data
public class ActivityVisibleVO {

    /** 当前用户是否可见活动 */
    private Boolean visible;

    /** 晚会标题（不可见时为 null） */
    private String title;
}
