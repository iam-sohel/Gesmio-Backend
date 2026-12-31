package com.gesmio.platform.identity.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.identity.entity.MfaCredential;
import com.gesmio.platform.identity.repository.MfaCredentialRepository;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class MfaServiceTest {
    private MfaCredentialRepository repository; private PasswordEncoder encoder; private MfaService service;
    private UUID userId;
    @BeforeEach void setUp() {
        repository=mock(MfaCredentialRepository.class); encoder=mock(PasswordEncoder.class); userId=UUID.randomUUID();
        service=new MfaService(repository,encoder,mock(AuditService.class),Base64.getEncoder().encodeToString(new byte[32]));
    }
    @Test void rejectsInvalidEncryptionKeyLength() {
        assertThrows(IllegalStateException.class,()->new MfaService(repository,encoder,mock(AuditService.class),Base64.getEncoder().encodeToString(new byte[16])));
    }
    @Test void startsEnrollmentAndPersistsEncryptedPendingSecret() {
        when(repository.findByUserId(userId)).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(i->i.getArgument(0));
        MfaService.Enrollment enrollment=service.beginEnrollment(userId,"person@example.com");
        assertNotNull(enrollment.secret()); assertTrue(enrollment.otpauthUri().startsWith("otpauth://totp/"));
        assertFalse(enrollment.otpauthUri().contains(" "));
        verify(repository).save(argThat(c->c.getPendingSecretEncrypted()!=null && !c.getPendingSecretEncrypted().equals(enrollment.secret())));
    }
    @Test void rejectsConfirmationWithoutEnrollment() {
        when(repository.findByUserId(userId)).thenReturn(Optional.empty());
        assertThrows(BadRequestException.class,()->service.confirmEnrollment(userId,"123456"));
    }
    @Test void rejectsInvalidTotpCode() {
        MfaCredential credential=new MfaCredential(); credential.setUserId(userId);
        when(repository.findByUserId(userId)).thenReturn(Optional.of(credential));
        assertThrows(BadRequestException.class,()->service.confirmEnrollment(userId,"bad"));
        verify(repository,never()).save(any());
    }
    @Test void disabledMfaDoesNotBlockLoginVerification() {
        when(repository.findByUserIdForUpdate(userId)).thenReturn(Optional.empty());
        assertTrue(service.verifyLoginCode(userId,"123456"));
    }
    @Test void enabledMfaRejectsBlankCode() {
        MfaCredential credential=new MfaCredential(); credential.setEnabled(true);
        when(repository.findByUserIdForUpdate(userId)).thenReturn(Optional.of(credential));
        assertFalse(service.verifyLoginCode(userId," "));
    }
}
