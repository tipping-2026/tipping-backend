package com.tipping.push.dto;

import com.tipping.auth.entity.Notification;
import java.time.LocalDateTime;

// 알림함 한 건 (U-14)
public record NotificationResponse(Long id, String type, String message, boolean read, LocalDateTime createdAt) {

    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getId(), n.getType(), n.getMessage(), n.getReadAt() != null, n.getCreatedAt());
    }
}
