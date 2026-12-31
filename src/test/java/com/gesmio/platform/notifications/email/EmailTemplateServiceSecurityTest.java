package com.gesmio.platform.notifications.email;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class EmailTemplateServiceSecurityTest {
    private final EmailTemplateService service=new EmailTemplateService();
    @Test void escapesHtmlInVerificationDisplayName() {
        var content=service.accountVerification("<script>alert(1)</script>","https://gesmio.example/verify?token=abc");
        assertFalse(content.htmlBody().contains("<script>"));
        assertTrue(content.htmlBody().contains("&lt;script&gt;"));
    }
    @Test void rejectsJavascriptVerificationUrl() {
        assertThrows(IllegalArgumentException.class,()->service.accountVerification("User","javascript:alert(1)"));
    }
    @Test void rejectsUrlWithEmbeddedCredentials() {
        assertThrows(IllegalArgumentException.class,()->service.passwordReset("User","https://attacker:secret@example.com/reset"));
    }
    @Test void rejectsUnsupportedLeaveDecision() {
        assertThrows(IllegalArgumentException.class,()->service.leaveDecision("User","PENDING","1 Jan",""));
    }
    @Test void escapesLeaveCommentInHtml() {
        var content=service.leaveDecision("User","APPROVED","1 Jan","<img src=x onerror=alert(1)>");
        assertFalse(content.htmlBody().contains("<img"));
        assertTrue(content.htmlBody().contains("&lt;img"));
    }
}
