package com.gym.lesson.security;

import java.util.function.Supplier;

/**
 * 分馆数据范围（v1.5.0）：当前请求所属的分馆，数据层按它自动给 SQL 追加 branch_id 条件。
 *
 * 由 {@link com.gym.lesson.config.BranchScopeInterceptor} 在每个请求进入时按登录态设置、请求结束时清空。
 * 超级管理员与没有登录态的调用（定时任务、启动初始化）不设置——不过滤，看全部数据。
 * 单元测试直接调服务层时没有请求上下文，要验证分馆隔离就用 {@link #call} 显式带上分馆。
 */
public final class BranchScope {

    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

    private BranchScope() {
    }

    /** 当前分馆 ID；null 表示不按分馆过滤（超管 / 系统任务） */
    public static Long get() {
        return CURRENT.get();
    }

    public static void set(Long branchId) {
        if (branchId == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(branchId);
        }
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** 在指定分馆的数据范围内执行并返回结果（测试与内部调用用），执行完恢复原状 */
    public static <T> T call(Long branchId, Supplier<T> action) {
        Long previous = CURRENT.get();
        set(branchId);
        try {
            return action.get();
        } finally {
            set(previous);
        }
    }

    /** 在指定分馆的数据范围内执行（测试与内部调用用），执行完恢复原状 */
    public static void run(Long branchId, Runnable action) {
        call(branchId, () -> {
            action.run();
            return null;
        });
    }

    /**
     * 新建一条「归属于操作人」的数据时该记的分馆：请求上下文里已有分馆就用它，否则取操作人档案上的分馆
     * （单测与系统任务没有请求上下文）。归属到别的对象的数据（学员的流水、教练的班级）直接取那个对象的分馆，
     * 不要用这里的结果——超管跨馆代建时两者会不一样。
     */
    public static long of(LoginUser op) {
        Long scoped = CURRENT.get();
        if (scoped != null) {
            return scoped;
        }
        return op == null || op.getBranchId() == null ? 1L : op.getBranchId();
    }
}
