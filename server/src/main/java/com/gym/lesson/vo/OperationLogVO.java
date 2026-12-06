package com.gym.lesson.vo;

import com.gym.lesson.entity.OperationLog;
import lombok.Data;

/** 操作日志行 */
@Data
public class OperationLogVO {

    private Long id;
    private String realName;
    private String role;
    private String action;
    private String target;
    private String detail;
    private String ip;
    private java.time.LocalDateTime createdAt;

    public static OperationLogVO from(OperationLog l) {
        OperationLogVO v = new OperationLogVO();
        v.setId(l.getId());
        v.setRealName(l.getRealName());
        v.setAction(l.getAction());
        v.setTarget(l.getTarget());
        v.setDetail(l.getDetail());
        v.setIp(l.getIp());
        v.setCreatedAt(l.getCreatedAt());
        return v;
    }
}
