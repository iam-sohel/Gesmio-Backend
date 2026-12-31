package com.gesmio.platform.notifications.email;

import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Sends queued messages and retries transient SMTP failures with exponential backoff. */
@Component
@ConditionalOnProperty(prefix = "app.email", name = "enabled", havingValue = "true")
public class GmailEmailOutboxWorker {

    private static final int BATCH_SIZE = 20;
    private static final long PROCESSING_LEASE_SECONDS = 600;

    private final JdbcTemplate jdbc;
    private final JavaMailSender mailSender;
    private final String from;
    private final String fromName;
    private final int maxAttempts;
    private final TransactionTemplate transactionTemplate;

    public GmailEmailOutboxWorker(
            JdbcTemplate jdbc,
            JavaMailSender mailSender,
            @Value("${app.email.from}") String from,
            @Value("${app.email.from-name:Gesmio}") String fromName,
            @Value("${app.email.max-attempts:5}") int maxAttempts,
            @Value("${spring.mail.password:}") String appPassword,
            PlatformTransactionManager transactionManager) {
        if (from == null || from.isBlank()) {
            throw new IllegalStateException(
                    "GMAIL_USERNAME must be configured when EMAIL_ENABLED=true");
        }
        if (appPassword == null || appPassword.isBlank()) {
            throw new IllegalStateException(
                    "GMAIL_APP_PASSWORD must be configured when EMAIL_ENABLED=true");
        }
        this.jdbc = jdbc;
        this.mailSender = mailSender;
        this.from = from;
        this.fromName = fromName;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${app.email.poll-interval-ms:10000}")
    public void dispatchBatch() {
        Instant staleBefore = Instant.now().minusSeconds(PROCESSING_LEASE_SECONDS);
        jdbc.update("""
                UPDATE email_outbox
                   SET status = CASE WHEN attempts >= LEAST(max_attempts, ?) THEN 'FAILED' ELSE 'PENDING' END,
                       next_attempt_at = ?,
                       processing_at = NULL
                 WHERE status = 'PROCESSING'
                   AND processing_at < ?
                """, maxAttempts, Instant.now(), staleBefore);

        for (int i = 0; i < BATCH_SIZE; i++) {
            Message message = claimNext();
            if (message == null) {
                return;
            }
            try {
                MimeMessage mime = mailSender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(mime, "UTF-8");
                helper.setFrom(from, fromName);
                helper.setTo(message.recipient());
                helper.setSubject(message.subject());
                helper.setText(message.body(), message.html());
                mailSender.send(mime);
                markSent(message);
            } catch (Exception ex) {
                markFailure(message, ex);
            }
        }
    }

    protected Message claimNext() {
        return transactionTemplate.execute(status -> {
            List<Message> rows = jdbc.query("""
                    SELECT id, recipient, subject, body, html, attempts, max_attempts
                      FROM email_outbox
                     WHERE status = 'PENDING'
                       AND next_attempt_at <= ?
                     ORDER BY created_at
                     FOR UPDATE SKIP LOCKED
                     LIMIT 1
                    """,
                    (rs, row) -> new Message(
                            rs.getObject("id", UUID.class),
                            rs.getString("recipient"),
                            rs.getString("subject"),
                            rs.getString("body"),
                            rs.getBoolean("html"),
                            rs.getInt("attempts"),
                            rs.getInt("max_attempts"),
                            null),
                    Instant.now());

            if (rows.isEmpty()) {
                return null;
            }

            Message selected = rows.get(0);
            Instant claimTime = Instant.now();
            int updated = jdbc.update("""
                    UPDATE email_outbox
                       SET status = 'PROCESSING',
                           attempts = attempts + 1,
                           processing_at = ?
                     WHERE id = ? AND status = 'PENDING'
                    """, claimTime, selected.id());

            if (updated != 1) {
                return null;
            }

            return new Message(
                    selected.id(), selected.recipient(), selected.subject(), selected.body(),
                    selected.html(), selected.attempts(), selected.maxAttempts(), claimTime);
        });
    }

    protected void markSent(Message message) {
        jdbc.update("""
                UPDATE email_outbox
                   SET status = 'SENT', sent_at = ?, processing_at = NULL, last_error = NULL
                 WHERE id = ? AND status = 'PROCESSING' AND processing_at = ?
                """, Instant.now(), message.id(), message.claimedAt());
    }

    protected void markFailure(Message message, Exception ex) {
        int attempt = message.attempts() + 1;
        boolean exhausted = attempt >= Math.min(message.maxAttempts(), maxAttempts);
        long delaySeconds = Math.min(3600L, 30L * (1L << Math.min(attempt - 1, 7)));
        String error = ex.getClass().getSimpleName() + ": " + String.valueOf(ex.getMessage());
        if (error.length() > 1000) {
            error = error.substring(0, 1000);
        }

        jdbc.update("""
                UPDATE email_outbox
                   SET status = ?,
                       next_attempt_at = ?,
                       processing_at = NULL,
                       last_error = ?
                 WHERE id = ? AND status = 'PROCESSING' AND processing_at = ?
                """,
                exhausted ? "FAILED" : "PENDING",
                Instant.now().plusSeconds(delaySeconds),
                error,
                message.id(),
                message.claimedAt());
    }

    protected record Message(
            UUID id,
            String recipient,
            String subject,
            String body,
            boolean html,
            int attempts,
            int maxAttempts,
            Instant claimedAt) {
    }
}
