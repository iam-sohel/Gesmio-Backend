package com.gesmio.platform.announcements.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.gesmio.platform.TestAuth;
import com.gesmio.platform.announcements.entity.Announcement;
import com.gesmio.platform.announcements.repository.AnnouncementEmployeeTargetRepository;
import com.gesmio.platform.announcements.repository.AnnouncementRepository;
import com.gesmio.platform.announcements.repository.AnnouncementTargetRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.service.CurrentEmployeeService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AnnouncementServiceVisibilityTest {

    private AnnouncementRepository announcements;
    private AnnouncementTargetRepository departmentTargets;
    private AnnouncementEmployeeTargetRepository employeeTargets;
    private EmployeeRepository employees;
    private AnnouncementService service;
    private UUID userId;
    private UUID departmentId;

    @BeforeEach
    void setUp() {
        announcements = mock(AnnouncementRepository.class);
        departmentTargets = mock(AnnouncementTargetRepository.class);
        employeeTargets = mock(AnnouncementEmployeeTargetRepository.class);
        employees = mock(EmployeeRepository.class);
        service = new AnnouncementService(announcements, departmentTargets, employeeTargets,
                new CurrentEmployeeService(employees), mock(AuditService.class));
        userId = UUID.randomUUID();
        departmentId = UUID.randomUUID();
        Employee self = new Employee();
        self.setId(UUID.randomUUID());
        self.setDepartmentId(departmentId);
        when(employees.findByUserId(userId)).thenReturn(Optional.of(self));
        TestAuth.as(userId, "EMPLOYEE");
    }

    @AfterEach
    void tearDown() {
        TestAuth.clear();
    }

    @Test
    void employeeWithoutAnnouncementWritePermissionCannotCreateAnnouncement() {
        Announcement request = announcement("DRAFT", "ALL", userId);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.create(request));
        verify(announcements, never()).save(any());
    }

    @Test
    void hrCanCreateAnnouncementWithoutSeparateDynamicWritePermission() {
        TestAuth.as(UUID.randomUUID(), "HR");
        Announcement request = announcement("DRAFT", "ALL", UUID.randomUUID());
        when(announcements.save(any(Announcement.class))).thenAnswer(invocation -> {
            Announcement saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        Announcement saved = service.create(request);
        assertEquals("DRAFT", saved.getStatus());
        verify(announcements).save(any(Announcement.class));
    }

    @Test
    void employeeCannotReadAnotherUsersDraft() {
        Announcement draft = announcement("DRAFT", "ALL", UUID.randomUUID());
        when(announcements.findById(draft.getId())).thenReturn(Optional.of(draft));

        assertThrows(ResourceNotFoundException.class, () -> service.get(draft.getId()));
    }

    @Test
    void creatorCannotReadOwnDraftThroughEmployeeReadEndpoint() {
        Announcement draft = announcement("DRAFT", "ALL", userId);
        when(announcements.findById(draft.getId())).thenReturn(Optional.of(draft));

        assertThrows(ResourceNotFoundException.class, () -> service.get(draft.getId()));
    }

    @Test
    void creatorCanStillManageOwnDraftWithoutReadingItAsAnAnnouncement() {
        Announcement draft = announcement("DRAFT", "ALL", userId);
        when(announcements.findById(draft.getId())).thenReturn(Optional.of(draft));
        Announcement patch = new Announcement();
        patch.setTitle("Updated draft");
        patch.setContent("Updated content");

        assertThrows(ResourceNotFoundException.class, () -> service.get(draft.getId()));
        service.update(draft.getId(), patch);
        verify(announcements).save(draft);
        assertEquals("Updated draft", draft.getTitle());
    }

    @Test
    void employeeCannotReadDepartmentAnnouncementForAnotherDepartment() {
        Announcement deptNotice = announcement("PUBLISHED", "DEPARTMENT", UUID.randomUUID());
        when(announcements.findById(deptNotice.getId())).thenReturn(Optional.of(deptNotice));
        when(departmentTargets.existsByAnnouncementIdAndDepartmentId(deptNotice.getId(), departmentId))
                .thenReturn(false);

        assertThrows(ResourceNotFoundException.class, () -> service.get(deptNotice.getId()));
    }

    @Test
    void employeeCanReadPublishedAllAnnouncement() {
        Announcement all = announcement("PUBLISHED", "ALL", UUID.randomUUID());
        when(announcements.findById(all.getId())).thenReturn(Optional.of(all));

        assertSame(all, service.get(all.getId()));
    }

    @Test
    void employeeCannotReadEmployeeTargetedAnnouncementAddressedToSomeoneElse() {
        Announcement targeted = announcement("PUBLISHED", "EMPLOYEE", UUID.randomUUID());
        when(announcements.findById(targeted.getId())).thenReturn(Optional.of(targeted));
        when(employeeTargets.existsByAnnouncementIdAndEmployeeId(any(), any())).thenReturn(false);

        assertThrows(ResourceNotFoundException.class, () -> service.get(targeted.getId()));
    }

    private static Announcement announcement(String status, String audience, UUID createdBy) {
        Announcement a = new Announcement();
        a.setId(UUID.randomUUID());
        a.setTitle("t");
        a.setContent("c");
        a.setStatus(status);
        a.setAudienceType(audience);
        a.setCreatedBy(createdBy);
        return a;
    }
}
