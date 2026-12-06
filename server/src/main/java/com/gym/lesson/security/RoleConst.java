package com.gym.lesson.security;

/** 角色常量（PRD 3.1 四级角色） */
public final class RoleConst {

    public static final String SUPER_ADMIN = "SUPER_ADMIN";
    public static final String BRANCH_ADMIN = "BRANCH_ADMIN";
    public static final String COACH = "COACH";
    public static final String STUDENT = "STUDENT";

    private RoleConst() {
    }

    /** 管理侧角色（分馆长及以上，可看经营汇总/导出/系统管理） */
    public static boolean isManager(String role) {
        return SUPER_ADMIN.equals(role) || BRANCH_ADMIN.equals(role);
    }
}
