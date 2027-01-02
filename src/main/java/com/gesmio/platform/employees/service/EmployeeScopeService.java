package com.gesmio.platform.employees.service;

import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.ReportingRelationshipRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single source of truth for "which employees may the caller see" and "who may the caller approve".
 *
 * <ul>
 *   <li>ADMIN and HR are unscoped (organization-wide).</li>
 *   <li>Managers are scoped to their own profile plus the active reporting tree beneath it
 *       (recursive, cycle-safe); ordinary employees are scoped to their own profile only.
 *       A caller without a linked profile gets EMPLOYEE_PROFILE_NOT_LINKED.</li>
 *   <li>Approval authority stays with the direct manager; see {@link #isDirectReportOfCurrentUser}.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class EmployeeScopeService {

    private final ReportingRelationshipRepository reporting;
    private final CurrentEmployeeService currentEmployee;
    private final ZoneId zone;

    public EmployeeScopeService(ReportingRelationshipRepository reporting,
                                CurrentEmployeeService currentEmployee,
                                @Value("${app.timezone:UTC}") String timezone) {
        this.reporting = reporting;
        this.currentEmployee = currentEmployee;
        this.zone = ZoneId.of(timezone);
    }

    /**
     * Employee ids the current caller may read, or {@code null} when the caller is unscoped (ADMIN/HR).
     * The result always includes the caller's own employee id for scoped callers.
     */
    public Set<UUID> readableEmployeeIds() {
        if (SecurityUtils.isPrivileged()) {
            return null;
        }
        UUID self = currentEmployee.require().getId();
        Set<UUID> ids = new LinkedHashSet<>();
        ids.add(self);
        // A reporting relationship is not, by itself, permission to browse a team.
        // Only users carrying ROLE_MANAGER receive reporting-tree visibility.
        if (SecurityUtils.hasRole("MANAGER")) {
            ids.addAll(reportingTreeIdsOf(self));
        }
        return Collections.unmodifiableSet(ids);
    }

    /** True when the current caller may read the given employee's records. */
    public boolean canReadEmployee(UUID employeeId) {
        if (employeeId == null) {
            return false;
        }
        Set<UUID> readable = readableEmployeeIds();
        return readable == null || readable.contains(employeeId);
    }

    /**
     * Employee-directory profile access is intentionally narrower than attendance/leave data scope:
     * managers may open their own profile and active direct reports only, never indirect reports.
     */
    public boolean canReadEmployeeProfile(UUID employeeId) {
        if (employeeId == null) {
            return false;
        }
        if (SecurityUtils.isPrivileged()) {
            return true;
        }
        UUID selfId = currentEmployee.require().getId();
        if (employeeId.equals(selfId)) {
            return true;
        }
        return SecurityUtils.hasRole("MANAGER")
                && directReportIdsOf(selfId).contains(employeeId);
    }


    /** Enforces the role boundary for manager workspace endpoints; HR/Admin retain their global routes. */
    public void requireManagerOrPrivileged() {
        if (!SecurityUtils.hasRole("MANAGER") && !SecurityUtils.isPrivileged()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Manager role is required to access this resource");
        }
    }

    /** Active direct reports of the current caller (requires a linked profile). */
    public Set<UUID> currentDirectReportIds() {
        if (!SecurityUtils.hasRole("MANAGER")) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Manager role is required to access direct reports");
        }
        return directReportIdsOf(currentEmployee.require().getId());
    }

    /** True when the employee is an active direct report of the current caller. */
    public boolean isDirectReportOfCurrentUser(UUID employeeId) {
        if (employeeId == null) {
            return false;
        }
        if (!SecurityUtils.hasRole("MANAGER")) return false;
        Optional<Employee> self = currentEmployee.findOptional();
        return self.isPresent() && directReportIdsOf(self.get().getId()).contains(employeeId);
    }

    /** Active direct reports of a manager at today's date. */
    public Set<UUID> directReportIdsOf(UUID managerEmployeeId) {
        List<UUID> ids = reporting.findActiveDirectReportIds(managerEmployeeId, today());
        return Set.copyOf(ids);
    }

    /** Active reporting tree beneath a manager (all levels). The manager itself is excluded. */
    public Set<UUID> reportingTreeIdsOf(UUID managerEmployeeId) {
        Set<UUID> visited = new HashSet<>();
        visited.add(managerEmployeeId);
        Set<UUID> result = new LinkedHashSet<>();
        Deque<UUID> queue = new ArrayDeque<>();
        queue.add(managerEmployeeId);
        while (!queue.isEmpty()) {
            UUID manager = queue.poll();
            for (UUID report : directReportIdsOf(manager)) {
                if (visited.add(report)) {
                    result.add(report);
                    queue.add(report);
                }
            }
        }
        return result;
    }

    private LocalDate today() {
        return LocalDate.now(zone);
    }
}
