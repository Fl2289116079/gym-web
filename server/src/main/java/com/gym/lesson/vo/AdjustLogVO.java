package com.gym.lesson.vo;

import com.gym.lesson.entity.LessonAdjustLog;
import lombok.Data;

/** 课时调整留痕行 */
@Data
public class AdjustLogVO {

    private Long id;
    private Long studentId;
    private String studentName;
    private Integer delta;
    private Integer beforeCount;
    private Integer afterCount;
    private String reason;
    private String operatorName;
    private String createdAt;

    public static AdjustLogVO from(LessonAdjustLog l) {
        AdjustLogVO v = new AdjustLogVO();
        v.setId(l.getId());
        v.setStudentId(l.getStudentId());
        v.setDelta(l.getDelta());
        v.setBeforeCount(l.getBeforeCount());
        v.setAfterCount(l.getAfterCount());
        v.setReason(l.getReason());
        v.setCreatedAt(l.getCreatedAt() == null ? null : l.getCreatedAt().toString());
        return v;
    }
}
