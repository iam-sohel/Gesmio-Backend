package com.gesmio.platform.employees.service;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manager workspace team list. The manager is always derived from the authenticated principal;
 * no manager identifier is accepted from the caller.
 */
@Service
@Transactional(readOnly = true)
public class ManagerTeamService {

    /** Employed, non-terminated statuses shown in the team list. */
    static final Set<String> TEAM_STATUSES = Set.of("ACTIVE", "ON_LEAVE");

    private final EmployeeRepository employees;
    private final EmployeeScopeService scope;
    private final CurrentEmployeeService currentEmployee;

    public ManagerTeamService(EmployeeRepository employees, EmployeeScopeService scope,
                              CurrentEmployeeService currentEmployee) {
        this.employees = employees;
        this.scope = scope;
        this.currentEmployee = currentEmployee;
    }

    public PageResponse<TeamMemberView> team(Pageable pageable) {
        if (!com.gesmio.platform.common.security.SecurityUtils.hasRole("MANAGER")) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Manager role is required to access the team endpoint");
        }
        UUID managerId = currentEmployee.require().getId();
        // The endpoint contract is direct reports only. Indirect reports must not be
        // added through a caller-controlled query flag.
        Set<UUID> ids = scope.directReportIdsOf(managerId);
        if (ids.isEmpty()) {
            return PageResponse.of(Page.empty(pageable));
        }
        Page<Employee> page = employees.findByIdInAndEmploymentStatusIn(ids, TEAM_STATUSES, pageable);
        return PageResponse.of(page.map(TeamMemberView::from));
    }

    /** Minimal projection. The Employee model carries no name or e-mail fields, so none are exposed. */
    public record TeamMemberView(
            UUID employeeId,
            String employeeCode,
            UUID departmentId,
            UUID designationId,
            String employmentStatus) {

        static TeamMemberView from(Employee e) {
            return new TeamMemberView(e.getId(), e.getEmployeeCode(), e.getDepartmentId(),
                    e.getDesignationId(), e.getEmploymentStatus());
        }
    }
}
