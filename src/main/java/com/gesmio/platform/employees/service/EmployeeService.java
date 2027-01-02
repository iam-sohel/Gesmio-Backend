package com.gesmio.platform.employees.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class EmployeeService {
    private static final Set<String> FILTERS = Set.of("userId", "departmentId", "designationId", "employeeCode", "joiningDate", "employmentStatus");
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "INACTIVE", "ON_LEAVE", "TERMINATED");
    private final EmployeeRepository repository;
    private final AuditService auditService;
    private final EmployeeScopeService scope;

    public EmployeeService(EmployeeRepository repository, AuditService auditService, EmployeeScopeService scope) {
        this.repository = repository;
        this.auditService = auditService;
        this.scope = scope;
    }

    /** Organization-wide directory: HR and Admin only. */
    @Transactional(readOnly = true)
    public PageResponse<Employee> list(Map<String, String> filters, Pageable pageable) {
        if (!SecurityUtils.isPrivileged()) {
            throw new AccessDeniedException("Organization-wide employee listing requires HR or Admin");
        }
        Map<String, String> safe = filters == null ? Map.of() : filters;
        QueryRequestGuard.validate(Employee.class, safe, pageable);
        validateFilterKeys(safe);
        Specification<Employee> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            safe.forEach((key, raw) -> {
                if (RESERVED.contains(key)) return;
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + key + "' cannot be empty");
                String value = raw.trim();
                switch (key) {
                    case "userId", "departmentId", "designationId" -> predicates.add(cb.equal(root.get(key), parseUuid(key, value)));
                    case "employeeCode" -> predicates.add(cb.equal(cb.upper(root.get("employeeCode")), value.toUpperCase(Locale.ROOT)));
                    case "joiningDate" -> {
                        try { predicates.add(cb.equal(root.get("joiningDate"), LocalDate.parse(value))); }
                        catch (RuntimeException ex) { throw new BadRequestException("joiningDate must be yyyy-MM-dd"); }
                    }
                    case "employmentStatus" -> predicates.add(cb.equal(root.get("employmentStatus"), status(value)));
                    default -> throw new BadRequestException("Unsupported employee filter: " + key);
                }
            });
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<Employee> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    /** Single record: HR/Admin, the employee themself, or an employee within the caller's reporting tree. */
    @Transactional(readOnly = true)
    public Employee get(UUID id) {
        if (id == null) throw new BadRequestException("Employee ID is required");
        if (!scope.canReadEmployeeProfile(id)) {
            throw new AccessDeniedException("You are not authorized to view this employee profile");
        }
        return find(id);
    }

    public Employee create(Employee request) {
        requirePrivilegedEmployeeManagement();
        if (request == null) throw new BadRequestException("Employee request is required");
        String code = employeeCode(request.getEmployeeCode());
        if (repository.existsByEmployeeCodeIgnoreCase(code)) throw new BadRequestException("Employee code already exists: " + code);
        if (request.getJoiningDate() != null && request.getJoiningDate().isAfter(LocalDate.now()))
            throw new BadRequestException("Joining date cannot be in the future");
        Employee entity = new Employee();
        entity.setEmployeeCode(code);
        entity.setUserId(request.getUserId());
        entity.setDepartmentId(request.getDepartmentId());
        entity.setDesignationId(request.getDesignationId());
        entity.setJoiningDate(request.getJoiningDate());
        entity.setEmploymentStatus(request.getEmploymentStatus() == null ? "ACTIVE" : status(request.getEmploymentStatus()));
        Employee saved = repository.save(entity);
        auditService.record("CREATE", "employees", saved.getId(), "SUCCESS");
        return saved;
    }

    public Employee update(UUID id, Employee patch) {
        requirePrivilegedEmployeeManagement();
        if (patch == null) throw new BadRequestException("Employee update request is required");
        Employee entity = find(id);
        if (patch.getEmployeeCode() != null) {
            String code = employeeCode(patch.getEmployeeCode());
            if (!code.equalsIgnoreCase(entity.getEmployeeCode()) && repository.existsByEmployeeCodeIgnoreCaseAndIdNot(code, id))
                throw new BadRequestException("Employee code already exists: " + code);
            entity.setEmployeeCode(code);
        }
        if (patch.getUserId() != null) entity.setUserId(patch.getUserId());
        if (patch.getDepartmentId() != null) entity.setDepartmentId(patch.getDepartmentId());
        if (patch.getDesignationId() != null) entity.setDesignationId(patch.getDesignationId());
        if (patch.getJoiningDate() != null) {
            if (patch.getJoiningDate().isAfter(LocalDate.now())) throw new BadRequestException("Joining date cannot be in the future");
            entity.setJoiningDate(patch.getJoiningDate());
        }
        if (patch.getEmploymentStatus() != null) entity.setEmploymentStatus(status(patch.getEmploymentStatus()));
        Employee saved = repository.save(entity);
        auditService.record("UPDATE", "employees", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        requirePrivilegedEmployeeManagement();
        Employee entity = find(id);
        repository.delete(entity);
        repository.flush();
        auditService.record("DELETE", "employees", id, "SUCCESS");
    }

    private void requirePrivilegedEmployeeManagement() {
        if (!SecurityUtils.isPrivileged()) {
            throw new AccessDeniedException("Employee directory management requires HR or Admin");
        }
    }

    /** Unscoped lookup used by privileged employee-management write paths. */
    private Employee find(UUID id) {
        if (id == null) throw new BadRequestException("Employee ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Employee not found: " + id));
    }

    private void validateFilterKeys(Map<String, String> filters) {
        for (String key : filters.keySet()) if (!RESERVED.contains(key) && !FILTERS.contains(key))
            throw new BadRequestException("Filtering by '" + key + "' is not supported");
    }
    private UUID parseUuid(String field, String raw) {
        try { return UUID.fromString(raw); } catch (IllegalArgumentException ex) { throw new BadRequestException("Filter '" + field + "' must be a valid UUID"); }
    }
    private String employeeCode(String raw) {
        if (raw == null || raw.isBlank()) throw new BadRequestException("Employee code is required");
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (code.length() > 255 || !code.matches("^[A-Z0-9_-]+$")) throw new BadRequestException("Employee code format is invalid");
        return code;
    }
    private String status(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(value)) throw new BadRequestException("Invalid employment status: " + raw);
        return value;
    }
}
