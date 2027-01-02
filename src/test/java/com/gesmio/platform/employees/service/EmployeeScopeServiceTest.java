package com.gesmio.platform.employees.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.gesmio.platform.TestAuth;
import com.gesmio.platform.common.exception.EmployeeProfileNotLinkedException;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.repository.ReportingRelationshipRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmployeeScopeServiceTest {

    private ReportingRelationshipRepository reporting;
    private EmployeeRepository employees;
    private EmployeeScopeService scope;

    @BeforeEach
    void setUp() {
        reporting = mock(ReportingRelationshipRepository.class);
        employees = mock(EmployeeRepository.class);
        scope = new EmployeeScopeService(reporting, new CurrentEmployeeService(employees), "UTC");
    }

    @AfterEach
    void tearDown() {
        TestAuth.clear();
    }

    @Test
    void reportingTreeIsRecursiveAndCycleSafe() {
        UUID manager = UUID.randomUUID();
        UUID report = UUID.randomUUID();
        UUID grandReport = UUID.randomUUID();
        UUID greatGrandReport = UUID.randomUUID();
        when(reporting.findActiveDirectReportIds(eq(manager), any(LocalDate.class))).thenReturn(List.of(report));
        when(reporting.findActiveDirectReportIds(eq(report), any(LocalDate.class))).thenReturn(List.of(grandReport));
        // Cycle back to the manager must not loop forever nor leak the manager into the tree.
        when(reporting.findActiveDirectReportIds(eq(grandReport), any(LocalDate.class)))
                .thenReturn(List.of(manager, greatGrandReport));

        assertEquals(Set.of(report, grandReport, greatGrandReport), scope.reportingTreeIdsOf(manager));
    }

    @Test
    void scopedCallerWithoutProfileGetsProfileNotLinkedError() {
        UUID user = UUID.randomUUID();
        TestAuth.as(user, "EMPLOYEE");
        when(employees.findByUserId(user)).thenReturn(Optional.empty());

        assertThrows(EmployeeProfileNotLinkedException.class, scope::readableEmployeeIds);
    }

    @Test
    void privilegedCallerIsUnscoped() {
        TestAuth.as(UUID.randomUUID(), "HR");

        assertNull(scope.readableEmployeeIds());
        assertTrue(scope.canReadEmployee(UUID.randomUUID()));
    }

    @Test
    void ordinaryEmployeeCannotReadSubordinatesEvenIfReportingRowsExist() {
        UUID user = UUID.randomUUID();
        UUID selfId = UUID.randomUUID();
        UUID report = UUID.randomUUID();
        Employee self = new Employee();
        self.setId(selfId);
        TestAuth.as(user, "EMPLOYEE");
        when(employees.findByUserId(user)).thenReturn(Optional.of(self));
        when(reporting.findActiveDirectReportIds(eq(selfId), any(LocalDate.class))).thenReturn(List.of(report));

        assertEquals(Set.of(selfId), scope.readableEmployeeIds());
        assertFalse(scope.canReadEmployee(report));
        verify(reporting, never()).findActiveDirectReportIds(eq(selfId), any(LocalDate.class));
    }

    @Test
    void managerWithoutLinkedProfileGetsStandardProfileNotLinkedError() {
        UUID user = UUID.randomUUID();
        TestAuth.as(user, "MANAGER");
        when(employees.findByUserId(user)).thenReturn(Optional.empty());

        assertThrows(EmployeeProfileNotLinkedException.class,
                () -> scope.canReadEmployeeProfile(UUID.randomUUID()));
    }

    @Test
    void managerProfileAccessIsLimitedToSelfAndActiveDirectReports() {
        UUID user = UUID.randomUUID();
        UUID selfId = UUID.randomUUID();
        UUID directReport = UUID.randomUUID();
        UUID indirectReport = UUID.randomUUID();
        Employee self = new Employee();
        self.setId(selfId);
        TestAuth.as(user, "MANAGER");
        when(employees.findByUserId(user)).thenReturn(Optional.of(self));
        when(reporting.findActiveDirectReportIds(eq(selfId), any(LocalDate.class)))
                .thenReturn(List.of(directReport));

        assertTrue(scope.canReadEmployeeProfile(selfId));
        assertTrue(scope.canReadEmployeeProfile(directReport));
        assertFalse(scope.canReadEmployeeProfile(indirectReport));
    }

    @Test
    void managerCanReadOwnTreeButNotUnrelatedEmployees() {
        UUID user = UUID.randomUUID();
        UUID selfId = UUID.randomUUID();
        UUID report = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        Employee self = new Employee();
        self.setId(selfId);
        TestAuth.as(user, "MANAGER");
        when(employees.findByUserId(user)).thenReturn(Optional.of(self));
        when(reporting.findActiveDirectReportIds(eq(selfId), any(LocalDate.class))).thenReturn(List.of(report));

        assertTrue(scope.canReadEmployee(selfId));
        assertTrue(scope.canReadEmployee(report));
        assertFalse(scope.canReadEmployee(stranger));
    }
}
