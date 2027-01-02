package com.gesmio.platform.leave.service;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.employees.service.EmployeeScopeService;
import com.gesmio.platform.leave.entity.LeaveBalance;
import com.gesmio.platform.leave.repository.LeaveBalanceRepository;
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

/**
 * Read-only leave balance queries. ADMIN/HR see all balances; others see their own and their
 * reporting tree's balances. Mutations are owned by the leave workflow.
 */
@Service
@Transactional(readOnly = true)
public class LeaveBalanceService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "employeeId",
            "leavePolicyId",
            "leaveYear"
    );

    private final LeaveBalanceRepository repository;
    private final EmployeeScopeService scope;

    public LeaveBalanceService(LeaveBalanceRepository repository, EmployeeScopeService scope) {
        this.repository = repository;
        this.scope = scope;
    }

    public PageResponse<LeaveBalance> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) throw new BadRequestException("Filters and pagination are required");
        QueryRequestGuard.validate(LeaveBalance.class, filters, pageable);
        final Set<UUID> scopeIds = scope.readableEmployeeIds();
        Specification<LeaveBalance> specification = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            for (Map.Entry<String, String> entry : filters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) continue;
                if (!ALLOWED_FILTERS.contains(field)) throw new BadRequestException("Filtering by '" + field + "' is not allowed");
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter value cannot be empty: " + field);
                Path<?> path = root.get(field);
                predicates.add(cb.equal(path, convert(path.getJavaType(), field, raw)));
            }
            if (scopeIds != null) {
                predicates.add(root.get("employeeId").in(scopeIds));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<LeaveBalance> page = repository.findAll(specification, pageable);
        return PageResponse.of(page);
    }

    public LeaveBalance get(UUID id) {
        if (id == null) throw new BadRequestException("ID is required");
        LeaveBalance balance = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("leave_balances not found: " + id));
        if (!scope.canReadEmployee(balance.getEmployeeId())) {
            throw new ResourceNotFoundException("leave_balances not found: " + id);
        }
        return balance;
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
