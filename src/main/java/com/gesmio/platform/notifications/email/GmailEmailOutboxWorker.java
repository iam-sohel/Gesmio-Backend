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
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Sends queued messages and retries transient SMTP failures with exponential backoff. */
@Component
@ConditionalOnProperty(prefix = "app.email", name = "enabled", havingValue = "true")
public class GmailEmailOutboxWorker {
    private final JdbcTemplate jdbc;
    private final JavaMailSender mailSender;
    private final String from;
    private final String fromName;
    private final int maxAttempts;
    private final TransactionTemplate transactionTemplate;

    public GmailEmailOutboxWorker(JdbcTemplate jdbc, JavaMailSender mailSender,
            @Value("${app.email.from}") String from,
            @Value("${app.email.from-name:Gesmio}") String fromName,
            @Value("${app.email.max-attempts:5}") int maxAttempts,
            @Value("${spring.mail.password:}") String appPassword,
            PlatformTransactionManager transactionManager) {
        if (from == null || from.isBlank()) throw new IllegalStateException("GMAIL_USERNAME must be configured when EMAIL_ENABLED=true");
        if (appPassword == null || appPassword.isBlank()) throw new IllegalStateException("GMAIL_APP_PASSWORD must be configured when EMAIL_ENABLED=true");
        this.jdbc = jdbc;
        this.mailSender = mailSender;
        this.from = from;
        this.fromName = fromName;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${app.email.poll-interval-ms:10000}")
    public void dispatchBatch() {
        jdbc.update("UPDATE email_outbox SET status=CASE WHEN attempts >= max_attempts THEN 'FAILED' ELSE 'PENDING' END, next_attempt_at=?, processing_at=NULL WHERE status='PROCESSING' AND processing_at < ?", Instant.now(), Instant.now().minusSeconds(600));
        for (int i = 0; i < 20; i++) {
            Message message = claimNext();
            if (message == null) return;
            try {
                MimeMessage mime = mailSender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(mime, "UTF-8");
                helper.setFrom(from, fromName);
                helper.setTo(message.recipient());
                helper.setSubject(message.subject());
                helper.setText(message.body(), message.html());
                mailSender.send(mime);
                markSent(message.id());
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
                WHERE status = 'PENDING' AND next_attempt_at <= ?
                ORDER BY created_at
                FOR UPDATE SKIP LOCKED
                LIMIT 1
                """, (rs, row) -> new Message(rs.getObject("id", UUID.class), rs.getString("recipient"),
                rs.getString("subject"), rs.getString("body"), rs.getBoolean("html"),
                rs.getInt("attempts"), rs.getInt("max_attempts")), Instant.now());
        if (rows.isEmpty()) return null;
        Message m = rows.get(0);
        jdbc.update("UPDATE email_outbox SET status='PROCESSING', attempts=attempts+1, processing_at=? WHERE id=?", Instant.now(), m.id());
        return m;
        });
    }

    protected void markSent(UUID id) {
        jdbc.update("UPDATE email_outbox SET status='SENT', sent_at=?, processing_at=NULL, last_error=NULL WHERE id=?", Instant.now(), id);
    }

    protected void markFailure(Message message, Exception ex) {
        int attempt = message.attempts() + 1;
        boolean exhausted = attempt >= Math.min(message.maxAttempts(), maxAttempts);
        long delaySeconds = Math.min(3600L, 30L * (1L << Math.min(attempt - 1, 7)));
        String error = ex.getClass().getSimpleName() + ": " + String.valueOf(ex.getMessage());
        if (error.length() > 1000) error = error.substring(0, 1000);
        jdbc.update("UPDATE email_outbox SET status=?, next_attempt_at=?, processing_at=NULL, last_error=? WHERE id=?",
                exhausted ? "FAILED" : "PENDING", Instant.now().plusSeconds(delaySeconds), error, message.id());
    }

    private record Message(UUID id, String recipient, String subject, String body,
                           boolean html, int attempts, int maxAttempts) {}
}
