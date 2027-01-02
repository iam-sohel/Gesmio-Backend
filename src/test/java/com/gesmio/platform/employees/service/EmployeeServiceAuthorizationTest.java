package com.gesmio.platform.employees.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.gesmio.platform.TestAuth;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

class EmployeeServiceAuthorizationTest {

    @AfterEach
    void tearDown() {
        TestAuth.clear();
    }

    @Test
    void employeeCannotListOrganizationDirectory() {
        TestAuth.as(UUID.randomUUID(), "EMPLOYEE");
        EmployeeRepository repo = mock(EmployeeRepository.class);
        EmployeeScopeService scope = mock(EmployeeScopeService.class);
        EmployeeService service = new EmployeeService(repo, mock(AuditService.class), scope);

        assertThrows(AccessDeniedException.class,
                () -> service.list(Map.of(), PageRequest.of(0, 20)));
    }

    @Test
    void employeeCannotCreateEmployeeDirectoryRecord() {
        TestAuth.as(UUID.randomUUID(), "EMPLOYEE");
        EmployeeRepository repo = mock(EmployeeRepository.class);
        EmployeeService service = new EmployeeService(repo, mock(AuditService.class), mock(EmployeeScopeService.class));

        assertThrows(AccessDeniedException.class, () -> service.create(new com.gesmio.platform.employees.entity.Employee()));
        verifyNoInteractions(repo);
    }

    @Test
    void employeeCannotReadAnotherEmployeesRecord() {
        TestAuth.as(UUID.randomUUID(), "EMPLOYEE");
        UUID other = UUID.randomUUID();
        EmployeeRepository repo = mock(EmployeeRepository.class);
        EmployeeScopeService scope = mock(EmployeeScopeService.class);
        when(scope.canReadEmployee(other)).thenReturn(false);
        EmployeeService service = new EmployeeService(repo, mock(AuditService.class), scope);

        assertThrows(AccessDeniedException.class, () -> service.get(other));
        verify(repo, never()).findById(any());
    }
}
