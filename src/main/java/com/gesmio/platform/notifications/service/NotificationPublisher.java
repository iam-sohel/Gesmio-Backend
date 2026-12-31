package com.gesmio.platform.notifications.service;

import com.gesmio.platform.notifications.entity.Notification;
import com.gesmio.platform.notifications.repository.NotificationRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** Creates in-app notifications for other modules (leave, attendance, and other workflows). */
@Service
public class NotificationPublisher {

    private final NotificationRepository repository;

    public NotificationPublisher(NotificationRepository repository) {
        this.repository = repository;
    }

    /** Does nothing when recipientUserId is null. */
    @Transactional
    public void notify(
            UUID recipientUserId,
            String type,
            String title,
            String message,
            String referenceType,
            UUID referenceId) {
        if (recipientUserId == null) {
            return;
        }

        requireText(title, "Notification title", 255);
        validateOptional(type, "Notification type", 255);
        validateOptional(referenceType, "Reference type", 255);

        Notification notification = new Notification();
        notification.setRecipientUserId(recipientUserId);
        notification.setNotificationType(normalizeOptional(type));
        notification.setTitle(title.trim());
        notification.setMessage(truncateOptional(message, 255));
        notification.setReferenceType(normalizeOptional(referenceType));
        notification.setReferenceId(referenceId);
        repository.save(notification);
    }

    private static void requireText(String value, String field, int maxLength) {
        if (!StringUtils.hasText(value) || value.trim().length() > maxLength) {
            throw new IllegalArgumentException(field + " is required and must not exceed " + maxLength + " characters");
        }
    }

    private static void validateOptional(String value, String field, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(field + " must not exceed " + maxLength + " characters");
        }
    }

    private static String normalizeOptional(String value) {
        return value == null ? null : value.trim();
    }

    private static String truncateOptional(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.length() <= maxLength
                ? normalized
                : normalized.substring(0, maxLength);
    }
}
