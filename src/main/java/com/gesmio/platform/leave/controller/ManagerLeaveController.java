package com.gesmio.platform.leave.controller;

import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.common.exception.BusinessException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.repository.ReportingRelationshipRepository;
import com.gesmio.platform.leave.dto.LeaveDtos.DecisionRequest;
import com.gesmio.platform.leave.entity.LeaveRequest;
import com.gesmio.platform.leave.repository.LeaveRequestRepository;
import com.gesmio.platform.leave.service.LeaveWorkflowService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Approval actions for managers / HR / admins. */
@RestController
@RequestMapping("/api/v1/manager/leave-requests")
public class ManagerLeaveController {

    private final LeaveWorkflowService workflow;
    private final LeaveRequestRepository requests;
    private final EmployeeRepository employees;
    private final ReportingRelationshipRepository reporting;
    private final ZoneId zone;

    public ManagerLeaveController(LeaveWorkflowService workflow, LeaveRequestRepository requests,
                                  EmployeeRepository employees, ReportingRelationshipRepository reporting,
                                  @Value("${app.timezone}") String timezone) {
        this.workflow = workflow;
        this.requests = requests;
        this.employees = employees;
        this.reporting = reporting;
        this.zone = ZoneId.of(timezone);
    }

    /** HR/Admin see the global queue; managers see only requests from their active direct reports. */
    @GetMapping("/pending")
    public PageResponse<LeaveRequest> pending(
            @PageableDefault(size = 20, sort = "submittedAt", direction = Sort.Direction.ASC) Pageable pageable) {
        if (SecurityUtils.isPrivileged()) {
            return PageResponse.of(requests.findByStatus(LeaveWorkflowService.PENDING, pageable));
        }

        UUID currentUserId = SecurityUtils.currentUserId();
        Employee manager = employees.findByUserId(currentUserId)
                .orElseThrow(() -> new BusinessException("No employee profile is linked to this manager account"));
        List<UUID> reportIds = reporting.findActiveByManagerEmployeeId(manager.getId(), LocalDate.now(zone))
                .stream().map(r -> r.getEmployeeId()).toList();
        if (reportIds.isEmpty()) {
            return PageResponse.of(org.springframework.data.domain.Page.empty(pageable));
        }
        return PageResponse.of(requests.findByEmployeeIdInAndStatus(
                reportIds, LeaveWorkflowService.PENDING, pageable));
    }

    @PostMapping("/{id}/decision")
    public LeaveRequest decide(@PathVariable UUID id, @Valid @RequestBody DecisionRequest body) {
        return workflow.decide(id, body);
    }
}
