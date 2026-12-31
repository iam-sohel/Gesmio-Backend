package com.gesmio.platform.identity.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.identity.entity.Session;
import com.gesmio.platform.identity.repository.SessionRepository;
import com.gesmio.platform.identity.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SessionServiceTest {
    private SessionRepository sessions;
    private UserRepository users;
    private SessionService service;

    @BeforeEach
    void setUp() {
        sessions = mock(SessionRepository.class);
        users = mock(UserRepository.class);
        service = new SessionService(sessions, mock(AuditService.class), users);
    }

    @Test
    void rejectsNullSession() {
        assertThrows(BadRequestException.class, () -> service.create(null));
        verifyNoInteractions(sessions);
    }

    @Test
    void rejectsSessionWithoutUserId() {
        Session session = new Session();
        assertThrows(BadRequestException.class, () -> service.create(session));
        verify(sessions, never()).save(any());
    }

    @Test
    void rejectsSessionForUnknownUser() {
        Session session = validSession();
        when(users.existsById(session.getUserId())).thenReturn(false);
        assertThrows(ResourceNotFoundException.class, () -> service.create(session));
        verify(sessions, never()).save(any());
    }

    @Test
    void rejectsExpiredSession() {
        Session session = validSession();
        session.setExpiresAt(Instant.now().minusSeconds(1));
        when(users.existsById(session.getUserId())).thenReturn(true);
        assertThrows(BadRequestException.class, () -> service.create(session));
        verify(sessions, never()).save(any());
    }

    private static Session validSession() {
        Session session = new Session();
        session.setId(UUID.randomUUID());
        session.setUserId(UUID.randomUUID());
        session.setTokenHash("hashed-token");
        session.setExpiresAt(Instant.now().plusSeconds(3600));
        return session;
    }
}
