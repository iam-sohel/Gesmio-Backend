package com.gesmio.platform.notifications.email;

import java.util.UUID;
import org.springframework.stereotype.Service;

/** Application-facing facade. Business modules can enqueue messages without calling SMTP directly. */
@Service
public class EmailNotificationService {
    private final EmailOutboxService outbox;
    private final EmailTemplateService templates;

    public EmailNotificationService(EmailOutboxService outbox, EmailTemplateService templates) {
        this.outbox = outbox;
        this.templates = templates;
    }

    public UUID sendAccountVerification(String recipient, String displayName, String verificationUrl) {
        var email = templates.accountVerification(displayName, verificationUrl);
        return outbox.enqueue(recipient, email.subject(), email.htmlBody(), email.html());
    }

    public UUID sendPasswordReset(String recipient, String displayName, String resetUrl) {
        var email = templates.passwordReset(displayName, resetUrl);
        return outbox.enqueue(recipient, email.subject(), email.htmlBody(), email.html());
    }

    public UUID sendLeaveDecision(String recipient, String displayName, String decision, String dates, String comment) {
        var email = templates.leaveDecision(displayName, decision, dates, comment);
        return outbox.enqueue(recipient, email.subject(), email.htmlBody(), email.html());
    }
}
