package com.gesmio.platform.notifications.email;

import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

/** Small, dependency-free HTML/text templates for common Gesmio transactional emails. */
@Service
public class EmailTemplateService {
    public EmailContent accountVerification(String displayName, String verificationUrl) {
        String name = safe(displayName);
        String url = safeUrl(verificationUrl);
        return new EmailContent("Verify your Gesmio account",
                "Hello " + plain(displayName) + ",\n\nVerify your Gesmio account using this link: " + verificationUrl,
                "<p>Hello " + name + ",</p><p>Verify your Gesmio account:</p><p><a href=\"" + url + "\">Verify account</a></p>", true);
    }

    public EmailContent passwordReset(String displayName, String resetUrl) {
        String name = safe(displayName);
        String url = safeUrl(resetUrl);
        return new EmailContent("Reset your Gesmio password",
                "Hello " + plain(displayName) + ",\n\nUse this one-time password reset link: " + resetUrl + "\nIf you did not request this, ignore this email.",
                "<p>Hello " + name + ",</p><p>Use this one-time password reset link:</p><p><a href=\"" + url + "\">Reset password</a></p><p>If you did not request this, ignore this email.</p>", true);
    }

    public EmailContent leaveDecision(String displayName, String decision, String leaveDates, String comment) {
        String subject = "Your Gesmio leave request was " + plain(decision);
        String text = "Hello " + plain(displayName) + ",\n\nYour leave request for " + plain(leaveDates)
                + " was " + plain(decision) + ".\n" + plain(comment);
        String html = "<p>Hello " + safe(displayName) + ",</p><p>Your leave request for " + safe(leaveDates)
                + " was " + safe(decision) + ".</p><p>" + safe(comment) + "</p>";
        return new EmailContent(subject, text, html, true);
    }

    private String safe(String value) { return HtmlUtils.htmlEscape(value == null ? "" : value); }
    private String safeUrl(String value) {
        if (value == null) throw new IllegalArgumentException("Email action URL is required");
        java.net.URI uri = java.net.URI.create(value);
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme()))
            throw new IllegalArgumentException("Email action URL must use HTTP or HTTPS");
        return safe(value);
    }
    private String plain(String value) { return value == null ? "" : value; }

    public record EmailContent(String subject, String textBody, String htmlBody, boolean html) {}
}
