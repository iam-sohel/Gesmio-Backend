package com.gesmio.platform.authorization.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.authorization.entity.Role;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.authorization.repository.RolePermissionRepository;
import com.gesmio.platform.identity.repository.SessionRepository;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.BusinessException;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RoleServiceTest {
    private RoleRepository roles; private UserRoleRepository userRoles;
    private RolePermissionRepository rolePermissions; private RoleService service;
    @BeforeEach void setUp() {
        roles=mock(RoleRepository.class); userRoles=mock(UserRoleRepository.class);
        rolePermissions=mock(RolePermissionRepository.class);
        service=new RoleService(roles,mock(AuditService.class),userRoles,rolePermissions,mock(SessionRepository.class));
    }
    @Test void createsNormalizedCustomRoleAndForcesSystemFalse() {
        when(roles.findByCode("MANAGER")).thenReturn(Optional.empty());
        when(roles.save(any())).thenAnswer(i->i.getArgument(0));
        Role input=new Role(); input.setCode(" manager "); input.setName("Manager"); input.setSystem(true);
        Role saved=service.create(input);
        assertEquals("MANAGER",saved.getCode()); assertFalse(saved.getSystem());
    }
    @Test void rejectsDuplicateRoleCode() {
        when(roles.findByCode("MANAGER")).thenReturn(Optional.of(new Role()));
        Role input=new Role(); input.setCode("manager"); input.setName("Manager");
        assertThrows(BadRequestException.class,()->service.create(input)); verify(roles,never()).save(any());
    }
    @Test void preventsSystemRoleDeletion() {
        UUID id=UUID.randomUUID(); Role system=new Role(); system.setId(id); system.setSystem(true);
        when(roles.findById(id)).thenReturn(Optional.of(system));
        assertThrows(BusinessException.class,()->service.delete(id)); verify(roles,never()).delete(any(Role.class));
    }
    @Test void preventsDeletingRoleStillAssignedToUsers() {
        UUID id=UUID.randomUUID(); Role custom=new Role(); custom.setId(id); custom.setSystem(false);
        when(roles.findById(id)).thenReturn(Optional.of(custom)); when(userRoles.existsByRoleId(id)).thenReturn(true);
        assertThrows(BusinessException.class,()->service.delete(id)); verify(roles,never()).delete(any(Role.class));
    }
}
