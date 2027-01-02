package com.gesmio.platform.leave.controller;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.leave.dto.LeaveDtos.DecisionRequest;
import com.gesmio.platform.leave.entity.LeaveBalance;
import com.gesmio.platform.leave.entity.LeaveRequest;
import com.gesmio.platform.leave.service.LeaveBalanceService;
import com.gesmio.platform.leave.service.LeaveApprovalService;
import com.gesmio.platform.leave.entity.LeaveApproval;
import com.gesmio.platform.leave.service.LeaveRequestService;
import com.gesmio.platform.leave.service.LeaveWorkflowService;
import com.gesmio.platform.employees.service.EmployeeScopeService;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manager, HR and admin leave views and decisions. Reads are scoped server-side:
 * managers see their reporting tree, HR/Admin see everything.
 */
@RestController
@RequestMapping("/api/v1/manager/leave-requests")
public class ManagerLeaveController {

    private final LeaveWorkflowService workflow;
    private final LeaveRequestService requests;
    private final LeaveBalanceService balances;
    private final EmployeeScopeService employeeScope;
    private final LeaveApprovalService approvals;

    public ManagerLeaveController(LeaveWorkflowService workflow, LeaveRequestService requests,
                                  LeaveBalanceService balances, EmployeeScopeService employeeScope,
                                  LeaveApprovalService approvals) {
        this.workflow = workflow;
        this.requests = requests;
        this.balances = balances;
        this.employeeScope = employeeScope;
        this.approvals = approvals;
    }

    /** Requests awaiting this caller's decision (direct reports; HR/Admin: all). */
    @GetMapping("/pending")
    public PageResponse<LeaveRequest> pending(
            @PageableDefault(size = 20, sort = "submittedAt", direction = Sort.Direction.ASC) Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        return requests.pendingForCurrentApprover(pageable);
    }

    /** Leave requests within the caller's reporting tree. */
    @GetMapping("/team")
    public PageResponse<LeaveRequest> team(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20, sort = "submittedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        return requests.list(params, pageable);
    }

    /** Leave balances within the caller's reporting tree. */
    @GetMapping("/leave-balances")
    public PageResponse<LeaveBalance> teamBalances(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        return balances.list(params, pageable);
    }

    /** Approval history for requests belonging to the manager's direct reports. */
    @GetMapping("/approvals")
    public PageResponse<LeaveApproval> approvalHistory(
            @PageableDefault(size = 20, sort = "actedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        return approvals.teamHistory(pageable);
    }

    @PostMapping("/{id}/decision")
    public LeaveRequest decide(@PathVariable UUID id, @Valid @RequestBody DecisionRequest body) {
        employeeScope.requireManagerOrPrivileged();
        return workflow.decide(id, body);
    }
}
