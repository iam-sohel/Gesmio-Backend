package com.gesmio.platform.identity.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.identity.entity.User;
import com.gesmio.platform.identity.repository.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UserServiceTest {
    private UserRepository repository;
    private UserService service;
    private AuditService audit;

    @BeforeEach void setUp() {
        repository = mock(UserRepository.class); audit = mock(AuditService.class);
        service = new UserService(repository, audit);
    }

    @Test void createsUserWithNormalizedEmailAndDoesNotTrustSuppliedPasswordHash() {
        when(repository.existsByEmailIgnoreCase("person@example.com")).thenReturn(false);
        when(repository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        User request = new User(); request.setEmail(" Person@Example.com ");
        request.setStatus("ACTIVE"); request.setPasswordHash("attacker-controlled-hash");
        User saved = service.create(request);
        assertEquals("person@example.com", saved.getEmail());
        assertNull(saved.getPasswordHash());
        verify(repository).save(any(User.class));
    }

    @Test void rejectsDuplicateEmail() {
        when(repository.existsByEmailIgnoreCase("person@example.com")).thenReturn(true);
        User request = new User(); request.setEmail("person@example.com"); request.setStatus("ACTIVE");
        assertThrows(BadRequestException.class, () -> service.create(request));
        verify(repository, never()).save(any());
    }

    @Test void rejectsInvalidEmail() {
        User request = new User(); request.setEmail("not-an-email"); request.setStatus("ACTIVE");
        assertThrows(BadRequestException.class, () -> service.create(request));
        verifyNoInteractions(repository);
    }

    @Test void updatesStatusWithoutAllowingPasswordMutation() {
        UUID id = UUID.randomUUID(); User existing = new User(); existing.setId(id);
        existing.setEmail("person@example.com"); existing.setStatus("ACTIVE");
        when(repository.findById(id)).thenReturn(Optional.of(existing));
        User patch = new User(); patch.setStatus("INACTIVE"); patch.setPasswordHash("new-hash");
        assertThrows(BadRequestException.class, () -> service.update(id, patch));
        assertEquals("INACTIVE", existing.getStatus());
        verify(repository, never()).save(any());
    }

    @Test void blocksGenericHardDelete() {
        UUID id = UUID.randomUUID(); User existing = new User(); existing.setId(id);
        when(repository.findById(id)).thenReturn(Optional.of(existing));
        assertThrows(BadRequestException.class, () -> service.delete(id));
        verify(repository, never()).delete(any(User.class));
    }
}
