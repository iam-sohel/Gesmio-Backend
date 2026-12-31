package com.gesmio.platform.notifications.email;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EmailTemplateServiceTest {
    private final EmailTemplateService templates = new EmailTemplateService();

    @Test
    void escapesUserSuppliedHtmlInPasswordResetTemplate() {
        var email = templates.passwordReset("<script>alert(1)</script>", "https://gesmio.example/reset?token=abc");
        assertTrue(email.htmlBody().contains("&lt;script&gt;"));
        assertTrue(!email.htmlBody().contains("<script>"));
    }

    @Test
    void rejectsNonHttpActionUrls() {
        assertThrows(IllegalArgumentException.class,
                () -> templates.passwordReset("Employee", "javascript:alert(1)"));
    }
}
