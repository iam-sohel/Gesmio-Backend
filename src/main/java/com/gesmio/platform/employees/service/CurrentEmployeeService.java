package com.gesmio.platform.employees.service;

import com.gesmio.platform.common.exception.EmployeeProfileNotLinkedException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Resolves the employee profile linked to the logged-in user. */
@Service
public class CurrentEmployeeService {

    private final EmployeeRepository employees;

    public CurrentEmployeeService(EmployeeRepository employees) {
        this.employees = employees;
    }

    /** Non-throwing lookup for callers that can operate without a profile. */
    public Optional<Employee> findOptional() {
        UUID userId = SecurityUtils.currentUserIdOrNull();
        if (userId == null) {
            return Optional.empty();
        }
        return employees.findByUserId(userId);
    }

    /** Requires a linked profile; otherwise raises the standard EMPLOYEE_PROFILE_NOT_LINKED error. */
    public Employee require() {
        return findOptional().orElseThrow(EmployeeProfileNotLinkedException::new);
    }
}
