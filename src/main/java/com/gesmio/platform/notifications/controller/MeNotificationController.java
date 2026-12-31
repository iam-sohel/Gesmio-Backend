package com.gesmio.platform.notifications.controller;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.notifications.entity.Notification;
import com.gesmio.platform.notifications.repository.NotificationRepository;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/notifications")
@Transactional(readOnly = true)
public class MeNotificationController {

    private final NotificationRepository repository;

    public MeNotificationController(NotificationRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public PageResponse<Notification> mine(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return PageResponse.of(
                repository.findByRecipientUserId(SecurityUtils.currentUserId(), pageable)
        );
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount() {
        return Map.of(
                "unread",
                repository.countByRecipientUserIdAndReadAtIsNull(SecurityUtils.currentUserId())
        );
    }

    @PostMapping("/{id}/read")
    @Transactional
    public Notification markRead(@PathVariable UUID id) {
        UUID currentUserId = SecurityUtils.currentUserId();
        Notification notification = repository.findById(id)
                .filter(item -> currentUserId.equals(item.getRecipientUserId()))
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));

        if (notification.getReadAt() == null) {
            notification.setReadAt(Instant.now());
        }
        return notification;
    }

    @PostMapping("/read-all")
    @Transactional
    public Map<String, Integer> markAllRead() {
        int updated = repository.markAllRead(SecurityUtils.currentUserId(), Instant.now());
        return Map.of("updated", updated);
    }
}
