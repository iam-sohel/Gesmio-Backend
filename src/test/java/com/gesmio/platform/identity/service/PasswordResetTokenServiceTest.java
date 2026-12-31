package com.gesmio.platform.identity.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.identity.entity.PasswordResetToken;
import com.gesmio.platform.identity.repository.PasswordResetTokenRepository;
import com.gesmio.platform.identity.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PasswordResetTokenServiceTest {
    private PasswordResetTokenRepository repository; private UserRepository users; private PasswordResetTokenService service;
    @BeforeEach void setUp() {
        repository=mock(PasswordResetTokenRepository.class); users=mock(UserRepository.class);
        service=new PasswordResetTokenService(repository,mock(AuditService.class),users);
    }
    @Test void rejectsTokenForUnknownUser() {
        UUID userId=UUID.randomUUID(); when(users.existsById(userId)).thenReturn(false);
        PasswordResetToken token=token(userId,Instant.now().plusSeconds(600));
        assertThrows(ResourceNotFoundException.class,()->service.create(token)); verify(repository,never()).save(any());
    }
    @Test void rejectsExpiredToken() {
        UUID userId=UUID.randomUUID(); when(users.existsById(userId)).thenReturn(true);
        PasswordResetToken token=token(userId,Instant.now().minusSeconds(1));
        assertThrows(BadRequestException.class,()->service.create(token)); verify(repository,never()).save(any());
    }
    @Test void rejectsBlankTokenHash() {
        UUID userId=UUID.randomUUID(); when(users.existsById(userId)).thenReturn(true);
        PasswordResetToken token=token(userId,Instant.now().plusSeconds(600)); token.setTokenHash(" ");
        assertThrows(BadRequestException.class,()->service.create(token)); verify(repository,never()).save(any());
    }
    private static PasswordResetToken token(UUID userId,Instant expiry) {
        PasswordResetToken token=new PasswordResetToken(); token.setUserId(userId); token.setTokenHash("sha256-hash"); token.setExpiresAt(expiry); return token;
    }
}
