package com.gesmio.platform.identity.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.authorization.repository.PermissionRepository;
import com.gesmio.platform.authorization.repository.RolePermissionRepository;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.identity.entity.User;
import com.gesmio.platform.identity.repository.SessionRepository;
import com.gesmio.platform.identity.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceTest {
    private UserRepository users;
    private SessionRepository sessions;
    private PasswordEncoder encoder;
    private JwtService jwt;
    private AuditService audit;
    private MfaService mfa;
    private AuthService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        sessions = mock(SessionRepository.class);
        encoder = mock(PasswordEncoder.class);
        jwt = mock(JwtService.class);
        audit = mock(AuditService.class);
        mfa = mock(MfaService.class);
        service = new AuthService(users, mock(UserRoleRepository.class), mock(RoleRepository.class),
                mock(RolePermissionRepository.class), mock(PermissionRepository.class),
                mock(EmployeeRepository.class), sessions, encoder, jwt, audit, mfa);
    }

    @Test
    void rejectsUnknownUserWithoutIssuingToken() {
        when(users.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());
        assertThrows(BadCredentialsException.class,
                () -> service.login(" missing@example.com ", "wrong-password"));
        verify(jwt, never()).issue(any(), anyString(), anyCollection(), anyCollection(), any(), any());
        verify(sessions, never()).save(any());
        verify(audit).recordIndependent("LOGIN", "users", null, "FAILURE", null);
    }

    @Test
    void rejectsInactiveUserEvenWhenPasswordMatches() {
        User user = user("INACTIVE");
        when(users.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(user));
        when(encoder.matches("correct-password", "stored-hash")).thenReturn(true);

        assertThrows(BadCredentialsException.class,
                () -> service.login("user@example.com", "correct-password"));
        verify(sessions, never()).save(any());
        verify(audit).recordIndependent("LOGIN", "users", user.getId(), "DENIED_INACTIVE", user.getId());
    }

    @Test
    void requiresMfaBeforeIssuingAccessToken() {
        User user = user("ACTIVE");
        when(users.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(user));
        when(encoder.matches("correct-password", "stored-hash")).thenReturn(true);
        when(mfa.isEnabled(user.getId())).thenReturn(true);

        AuthService.LoginResult result = service.login("user@example.com", "correct-password");

        assertTrue(result.mfaRequired());
        assertNull(result.accessToken());
        verify(jwt, never()).issue(any(), anyString(), anyCollection(), anyCollection(), any(), any());
        verify(sessions, never()).save(any());
    }

    @Test
    void logoutDeletesSessionUsingSha256TokenHash() throws Exception {
        String token = "opaque-test-token";
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));

        service.logout("  " + token + "  ");

        verify(sessions).deleteByTokenHash(expectedHash);
    }

    @Test
    void logoutWithBlankTokenDoesNothing() {
        service.logout("  ");
        verifyNoInteractions(sessions);
    }

    private static User user(String status) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("user@example.com");
        user.setPasswordHash("stored-hash");
        user.setStatus(status);
        return user;
    }
}
