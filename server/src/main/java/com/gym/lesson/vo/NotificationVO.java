package com.gym.lesson.vo;

import com.gym.lesson.entity.Notification;
import lombok.Data;

import java.time.LocalDateTime;

/** 站内通知（v1.5.0） */
@Data
public class NotificationVO {

    private Long id;
    private String type;
    private String title;
    private String content;
    private String link;
    private boolean read;
    private LocalDateTime createdAt;

    public static NotificationVO from(Notification n) {
        NotificationVO v = new NotificationVO();
        v.setId(n.getId());
        v.setType(n.getType());
        v.setTitle(n.getTitle());
        v.setContent(n.getContent());
        v.setLink(n.getLink());
        v.setRead(n.isReadFlag());
        v.setCreatedAt(n.getCreatedAt());
        return v;
    }
}
