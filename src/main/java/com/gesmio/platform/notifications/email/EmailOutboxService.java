package com.gesmio.platform.notifications.email;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** Stores outgoing messages durably so business requests do not depend on SMTP availability. */
@Service
public class EmailOutboxService {
    private final JdbcTemplate jdbc;
    private final int maxAttempts;

    public EmailOutboxService(JdbcTemplate jdbc, @Value("${app.email.max-attempts:5}") int maxAttempts) {
        this.jdbc = jdbc;
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    @Transactional
    public UUID enqueue(String recipient, String subject, String body, boolean html) {
        if (!StringUtils.hasText(recipient) || recipient.length() > 320 || !recipient.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("A valid recipient email address is required");
        }
        if (!StringUtils.hasText(subject) || subject.length() > 255) {
            throw new IllegalArgumentException("Email subject is required and must be at most 255 characters");
        }
        if (body == null || body.length() > 1_000_000) {
            throw new IllegalArgumentException("Email body is required and must be at most 1 MB");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO email_outbox (id, recipient, subject, body, html, status, attempts, max_attempts, next_attempt_at, created_at)
                VALUES (?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)
                """, id, recipient.trim(), subject, body, html, maxAttempts, Instant.now(), Instant.now());
        return id;
    }
}
