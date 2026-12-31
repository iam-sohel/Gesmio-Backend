package com.gesmio.platform.leave.service;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.leave.entity.LeaveRequest;
import com.gesmio.platform.leave.repository.LeaveRequestRepository;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service. Mutations are owned by the leave workflow. */
@Service
@Transactional(readOnly = true)
public class LeaveRequestService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "employeeId",
            "leavePolicyId",
            "status",
            "startDate",
            "endDate"
    );

    private final LeaveRequestRepository repository;
    private final EmployeeRepository employees;

    public LeaveRequestService(LeaveRequestRepository repository, EmployeeRepository employees) {
        this.repository = repository;
        this.employees = employees;
    }

    public PageResponse<LeaveRequest> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) throw new BadRequestException("Filters and pagination are required");
        QueryRequestGuard.validate(LeaveRequest.class, filters, pageable);
        Map<String, String> safeFilters = new java.util.HashMap<>(filters);
        if (!canReadAll()) {
            UUID ownEmployeeId = currentEmployeeId();
            String requestedEmployee = safeFilters.get("employeeId");
            if (requestedEmployee != null && !ownEmployeeId.equals(convert(UUID.class, "employeeId", requestedEmployee))) {
                throw new ResourceNotFoundException("Leave request not found");
            }
            safeFilters.put("employeeId", ownEmployeeId.toString());
        }
        Specification<LeaveRequest> specification = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) continue;
                if (!ALLOWED_FILTERS.contains(field)) throw new BadRequestException("Filtering by '" + field + "' is not allowed");
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter value cannot be empty: " + field);
                Path<?> path = root.get(field);
                try {
                    predicates.add(cb.equal(path, convert(path.getJavaType(), field, raw)));
                } catch (RuntimeException ex) {
                    if (ex instanceof BadRequestException bad) throw bad;
                    throw new BadRequestException("Invalid value for filter '" + field + "': " + raw);
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<LeaveRequest> page = repository.findAll(specification, pageable);
        return PageResponse.of(page);
    }

    public LeaveRequest get(UUID id) {
        if (id == null) throw new BadRequestException("ID is required");
        LeaveRequest request = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Leave request not found"));
        if (!canReadAll() && !request.getEmployeeId().equals(currentEmployeeId())) {
            throw new ResourceNotFoundException("Leave request not found");
        }
        return request;
    }

    private boolean canReadAll() {
        return SecurityUtils.isPrivileged() || SecurityUtils.hasAuthority("PERM_LEAVE_READ");
    }

    private UUID currentEmployeeId() {
        Employee employee = employees.findByUserId(SecurityUtils.currentUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Employee profile not found"));
        return employee.getId();
    }

    private static Object convert(Class<?> target, String field, String raw) {
        try {
                    if (target == String.class) return raw.trim();
        if (target == UUID.class) return UUID.fromString(raw.trim());
        if (target == Integer.class || target == int.class) return Integer.valueOf(raw.trim());
        if (target == Boolean.class || target == boolean.class) {
            if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw)) throw new IllegalArgumentException("Expected true or false");
            return Boolean.valueOf(raw);
        }
        if (target == java.time.LocalDate.class) return java.time.LocalDate.parse(raw.trim());
        if (target == java.math.BigDecimal.class) return new java.math.BigDecimal(raw.trim());
        if (target == java.time.Instant.class) return java.time.Instant.parse(raw.trim());
        } catch (RuntimeException ex) {
            throw new BadRequestException("Invalid value for filter '" + field + "': " + raw);
        }
        throw new BadRequestException("Filtering by '" + field + "' is not supported");
    }
}
