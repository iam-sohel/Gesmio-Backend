package com.gesmio.platform.leave.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.entity.ReportingRelationship;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.repository.ReportingRelationshipRepository;
import com.gesmio.platform.leave.entity.LeaveRequest;
import com.gesmio.platform.leave.repository.LeaveRequestRepository;
import com.gesmio.platform.leave.service.LeaveWorkflowService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class ManagerLeaveControllerAuthorizationTest {

    private LeaveWorkflowService workflow;
    private LeaveRequestRepository requests;
    private EmployeeRepository employees;
    private ReportingRelationshipRepository reporting;
    private ManagerLeaveController controller;

    @BeforeEach
    void setUp() {
        workflow = mock(LeaveWorkflowService.class);
        requests = mock(LeaveRequestRepository.class);
        employees = mock(EmployeeRepository.class);
        reporting = mock(ReportingRelationshipRepository.class);
        controller = new ManagerLeaveController(workflow, requests, employees, reporting, "Asia/Kolkata");
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void managerQueueIsLimitedToActiveDirectReports() {
        UUID userId = UUID.randomUUID();
        UUID managerId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        Employee manager = new Employee();
        manager.setId(managerId);
        ReportingRelationship relationship = new ReportingRelationship();
        relationship.setEmployeeId(reportId);
        relationship.setManagerEmployeeId(managerId);
        var pageable = PageRequest.of(0, 20);

        authenticate(userId, "MANAGER");
        when(employees.findByUserId(userId)).thenReturn(Optional.of(manager));
        when(reporting.findActiveByManagerEmployeeId(managerId, LocalDate.now(ZoneId.of("Asia/Kolkata")))).thenReturn(List.of(relationship));
        when(requests.findByEmployeeIdInAndStatus(List.of(reportId), LeaveWorkflowService.PENDING, pageable))
                .thenReturn(new PageImpl<>(List.of()));

        controller.pending(pageable);

        verify(requests).findByEmployeeIdInAndStatus(List.of(reportId), LeaveWorkflowService.PENDING, pageable);
        verify(requests, never()).findByStatus(anyString(), any());
    }

    @Test
    void managerWithNoDirectReportsGetsAnEmptyQueue() {
        UUID userId = UUID.randomUUID();
        Employee manager = new Employee();
        manager.setId(UUID.randomUUID());
        var pageable = PageRequest.of(0, 20);

        authenticate(userId, "MANAGER");
        when(employees.findByUserId(userId)).thenReturn(Optional.of(manager));
        when(reporting.findActiveByManagerEmployeeId(manager.getId(), LocalDate.now(ZoneId.of("Asia/Kolkata")))).thenReturn(List.of());

        var response = controller.pending(pageable);

        assertEquals(0, response.totalElements());
        verifyNoInteractions(requests);
    }

    @Test
    void hrRetainsTheGlobalPendingQueue() {
        var pageable = PageRequest.of(0, 20);
        authenticate(UUID.randomUUID(), "HR");
        when(requests.findByStatus(LeaveWorkflowService.PENDING, pageable)).thenReturn(new PageImpl<>(List.of()));

        controller.pending(pageable);

        verify(requests).findByStatus(LeaveWorkflowService.PENDING, pageable);
        verifyNoInteractions(employees, reporting);
    }

    private static void authenticate(UUID userId, String role) {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .subject(userId.toString()).build();
        var authentication = new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
