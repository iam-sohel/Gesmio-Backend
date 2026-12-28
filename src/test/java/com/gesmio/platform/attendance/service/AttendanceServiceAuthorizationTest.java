package com.gesmio.platform.attendance.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.gesmio.platform.attendance.dto.AttendanceDtos.AdjustmentDecision;
import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import com.gesmio.platform.attendance.entity.AttendanceRecord;
import com.gesmio.platform.attendance.repository.AttendanceAdjustmentRepository;
import com.gesmio.platform.attendance.repository.AttendanceRecordRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BusinessException;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.entity.ReportingRelationship;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.repository.ReportingRelationshipRepository;
import com.gesmio.platform.notifications.service.NotificationPublisher;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class AttendanceServiceAuthorizationTest {

    private AttendanceRecordRepository records;
    private AttendanceAdjustmentRepository adjustments;
    private NotificationPublisher notifications;
    private AuditService audit;
    private EmployeeRepository employees;
    private ReportingRelationshipRepository reporting;
    private AttendanceService service;

    @BeforeEach
    void setUp() {
        records = mock(AttendanceRecordRepository.class);
        adjustments = mock(AttendanceAdjustmentRepository.class);
        notifications = mock(NotificationPublisher.class);
        audit = mock(AuditService.class);
        employees = mock(EmployeeRepository.class);
        reporting = mock(ReportingRelationshipRepository.class);
        service = new AttendanceService(records, adjustments, notifications, audit, employees, reporting, "Asia/Kolkata");
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void managerCannotReviewAdjustmentForAnotherManagersEmployee() {
        UUID managerUserId = UUID.randomUUID();
        UUID managerEmployeeId = UUID.randomUUID();
        UUID otherManagerEmployeeId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        UUID recordId = UUID.randomUUID();
        UUID adjustmentId = UUID.randomUUID();

        authenticate(managerUserId, "MANAGER");
        Employee manager = new Employee();
        manager.setId(managerEmployeeId);
        AttendanceAdjustment adjustment = pendingAdjustment(adjustmentId, recordId, UUID.randomUUID());
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeId(employeeId);
        ReportingRelationship relationship = new ReportingRelationship();
        relationship.setManagerEmployeeId(otherManagerEmployeeId);

        when(adjustments.findById(adjustmentId)).thenReturn(Optional.of(adjustment));
        when(employees.findByUserId(managerUserId)).thenReturn(Optional.of(manager));
        when(records.findById(recordId)).thenReturn(Optional.of(record));
        when(reporting.findActiveByEmployeeId(employeeId, LocalDate.now(ZoneId.of("Asia/Kolkata")))).thenReturn(Optional.of(relationship));

        assertThrows(BusinessException.class,
                () -> service.review(adjustmentId, new AdjustmentDecision("APPROVED")));

        assertEquals("PENDING", adjustment.getStatus());
        verifyNoInteractions(notifications, audit);
    }

    @Test
    void directManagerCanReviewTheirReportsAdjustment() {
        UUID managerUserId = UUID.randomUUID();
        UUID managerEmployeeId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        UUID recordId = UUID.randomUUID();
        UUID adjustmentId = UUID.randomUUID();

        authenticate(managerUserId, "MANAGER");
        Employee manager = new Employee();
        manager.setId(managerEmployeeId);
        AttendanceAdjustment adjustment = pendingAdjustment(adjustmentId, recordId, UUID.randomUUID());
        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeId(employeeId);
        ReportingRelationship relationship = new ReportingRelationship();
        relationship.setManagerEmployeeId(managerEmployeeId);

        when(adjustments.findById(adjustmentId)).thenReturn(Optional.of(adjustment));
        when(employees.findByUserId(managerUserId)).thenReturn(Optional.of(manager));
        when(records.findById(recordId)).thenReturn(Optional.of(record));
        when(reporting.findActiveByEmployeeId(employeeId, LocalDate.now(ZoneId.of("Asia/Kolkata")))).thenReturn(Optional.of(relationship));

        AttendanceAdjustment reviewed = service.review(adjustmentId, new AdjustmentDecision("REJECTED"));

        assertEquals("REJECTED", reviewed.getStatus());
        assertEquals(managerUserId, reviewed.getReviewedBy());
    }

    private static AttendanceAdjustment pendingAdjustment(UUID id, UUID recordId, UUID requestedBy) {
        AttendanceAdjustment adjustment = new AttendanceAdjustment();
        adjustment.setId(id);
        adjustment.setAttendanceRecordId(recordId);
        adjustment.setRequestedBy(requestedBy);
        adjustment.setStatus("PENDING");
        adjustment.setReason("Test adjustment");
        return adjustment;
    }

    private static void authenticate(UUID userId, String role) {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .subject(userId.toString()).build();
        var authentication = new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
