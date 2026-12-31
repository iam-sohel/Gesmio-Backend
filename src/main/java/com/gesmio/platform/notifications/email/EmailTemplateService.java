package com.gesmio.platform.notifications.email;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

/** HTML-escaped templates for common Gesmio transactional emails. */
@Service
public class EmailTemplateService {

    public EmailContent accountVerification(String displayName, String verificationUrl) {
        String name = safe(displayName);
        String url = safeUrl(verificationUrl);
        String text = "Hello " + plain(displayName)
                + ",\n\nVerify your Gesmio account using this link: " + verificationUrl;
        String html = "<p>Hello " + name + ",</p><p>Verify your Gesmio account:</p>"
                + "<p><a href=\"" + url + "\">Verify account</a></p>";
        return new EmailContent("Verify your Gesmio account", text, html, true);
    }

    public EmailContent passwordReset(String displayName, String resetUrl) {
        String name = safe(displayName);
        String url = safeUrl(resetUrl);
        String text = "Hello " + plain(displayName)
                + ",\n\nUse this one-time password reset link: " + resetUrl
                + "\nIf you did not request this, ignore this email.";
        String html = "<p>Hello " + name + ",</p><p>Use this one-time password reset link:</p>"
                + "<p><a href=\"" + url + "\">Reset password</a></p>"
                + "<p>If you did not request this, ignore this email.</p>";
        return new EmailContent("Reset your Gesmio password", text, html, true);
    }

    public EmailContent leaveDecision(
            String displayName,
            String decision,
            String leaveDates,
            String comment) {
        String normalizedDecision = normalizeDecision(decision);
        String subject = "Your Gesmio leave request was " + normalizedDecision.toLowerCase(Locale.ROOT);
        String text = "Hello " + plain(displayName) + ",\n\nYour leave request for "
                + plain(leaveDates) + " was " + normalizedDecision.toLowerCase(Locale.ROOT)
                + ".\n" + plain(comment);
        String html = "<p>Hello " + safe(displayName) + ",</p><p>Your leave request for "
                + safe(leaveDates) + " was " + safe(normalizedDecision.toLowerCase(Locale.ROOT))
                + ".</p><p>" + safe(comment) + "</p>";
        return new EmailContent(subject, text, html, true);
    }

    private static String normalizeDecision(String decision) {
        if (decision == null) {
            throw new IllegalArgumentException("Leave decision is required");
        }
        String normalized = decision.trim().toUpperCase(Locale.ROOT);
        if (!normalized.equals("APPROVED") && !normalized.equals("REJECTED")) {
            throw new IllegalArgumentException("Leave decision must be APPROVED or REJECTED");
        }
        return normalized;
    }

    private static String safe(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }

    private static String safeUrl(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Email action URL is required");
        }
        try {
            URI uri = new URI(value.trim());
            String scheme = uri.getScheme();
            if (!uri.isAbsolute()
                    || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
                throw new IllegalArgumentException("Email action URL must be an absolute HTTP or HTTPS URL");
            }
            return safe(uri.toASCIIString());
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Email action URL is invalid", ex);
        }
    }

    private static String plain(String value) {
        return value == null ? "" : value;
    }

    public record EmailContent(String subject, String textBody, String htmlBody, boolean html) {
    }
}
