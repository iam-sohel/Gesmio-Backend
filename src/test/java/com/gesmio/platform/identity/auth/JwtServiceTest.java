package com.gesmio.platform.identity.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import java.time.Instant;

class JwtServiceTest {
    @Test
    void calculatesConfiguredExpiry() {
        JwtService service = new JwtService(mock(JwtEncoder.class), 60, "gesmio", "gesmio-api");
        Instant issuedAt = Instant.parse("2027-01-01T00:00:00Z");
        assertEquals(Instant.parse("2027-01-01T01:00:00Z"), service.expiryFrom(issuedAt));
    }

    @Test
    void rejectsExpiryBelowMinimum() {
        assertThrows(IllegalStateException.class,
                () -> new JwtService(mock(JwtEncoder.class), 0, "gesmio", "gesmio-api"));
    }

    @Test
    void rejectsExpiryAboveMaximum() {
        assertThrows(IllegalStateException.class,
                () -> new JwtService(mock(JwtEncoder.class), 1441, "gesmio", "gesmio-api"));
    }

    @Test
    void rejectsBlankIssuerOrAudience() {
        assertThrows(IllegalStateException.class,
                () -> new JwtService(mock(JwtEncoder.class), 60, " ", "gesmio-api"));
        assertThrows(IllegalStateException.class,
                () -> new JwtService(mock(JwtEncoder.class), 60, "gesmio", " "));
    }
}
