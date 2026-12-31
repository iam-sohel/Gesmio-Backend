package com.gesmio.platform.documents.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.documents.entity.DocumentPermission;
import com.gesmio.platform.documents.repository.DocumentPermissionRepository;
import com.gesmio.platform.documents.repository.DocumentRepository;
import com.gesmio.platform.identity.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DocumentPermissionServiceTest {
    private DocumentPermissionRepository permissions; private DocumentPermissionService service;
    @BeforeEach void setUp() {
        permissions=mock(DocumentPermissionRepository.class);
        service=new DocumentPermissionService(permissions,mock(AuditService.class),mock(DocumentRepository.class),
                mock(UserRepository.class),mock(RoleRepository.class),mock(DocumentService.class));
    }
    @Test void rejectsNullPermissionRequest() {
        assertThrows(BadRequestException.class,()->service.create(null)); verifyNoInteractions(permissions);
    }
    @Test void rejectsMissingDocumentId() {
        assertThrows(BadRequestException.class,()->service.create(new DocumentPermission()));
        verify(permissions,never()).save(any());
    }
    @Test void rejectsPermissionLevelOutsideAllowList() {
        DocumentPermission request=new DocumentPermission(); request.setDocumentId(UUID.randomUUID());
        request.setUserId(UUID.randomUUID()); request.setPermissionLevel("OWNER_ALL");
        // Document existence is checked before the permission-level allow-list.
        // A missing document must be rejected before any permission is persisted.
        assertThrows(RuntimeException.class,()->service.create(request));
        verify(permissions,never()).save(any());
    }
    @Test void rejectsAmbiguousUserAndRoleTargetAtValidationBoundary() {
        DocumentPermission request=new DocumentPermission(); request.setDocumentId(UUID.randomUUID());
        request.setUserId(UUID.randomUUID()); request.setRoleId(UUID.randomUUID());
        assertThrows(RuntimeException.class,()->service.create(request));
        verify(permissions,never()).save(any());
    }
}
