package com.gym.lesson.common;

import java.math.BigDecimal;

/**
 * 课时数量口径（v1.9.0，V9.0 需求文档）：课时=上课小时数，按 0.5 步进、最多一位小数。
 * 例：1 小时的课扣 1、1.5 小时扣 1.5、2 小时扣 2；剩余课时可显示 10.5。
 */
public final class LessonHours {

    /** 最小单位 0.5 节 */
    public static final BigDecimal HALF = new BigDecimal("0.5");

    private LessonHours() {
    }

    public static BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    /** 课时数是否合法（0.5 的整数倍；0 允许，由调用方按场景决定是否拦截） */
    public static boolean isHalfStep(BigDecimal v) {
        return v != null && v.remainder(HALF).compareTo(BigDecimal.ZERO) == 0;
    }

    /** 排课时长 → 应扣课时：每半小时一档（四舍五入），不足半小时按 0.5 节算。如 90 分钟 → 1.5 */
    public static BigDecimal ofDuration(long minutes) {
        if (minutes <= 0) {
            return HALF;
        }
        long halfHours = Math.round(minutes / 30.0);
        return BigDecimal.valueOf(Math.max(halfHours, 1) * 30L).divide(new BigDecimal(60), 1, java.math.RoundingMode.HALF_UP);
    }

    /** 展示/留痕用文本：10.0 → 10，10.5 → 10.5 */
    public static String fmt(BigDecimal v) {
        BigDecimal n = nvl(v);
        return n.compareTo(BigDecimal.ZERO) == 0 ? "0" : n.stripTrailingZeros().toPlainString();
    }
}
