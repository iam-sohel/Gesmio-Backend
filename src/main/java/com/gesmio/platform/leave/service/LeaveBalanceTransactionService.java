package com.gesmio.platform.leave.service;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.leave.entity.LeaveBalanceTransaction;
import com.gesmio.platform.leave.repository.LeaveBalanceTransactionRepository;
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
public class LeaveBalanceTransactionService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "leaveBalanceId",
            "leaveRequestId",
            "transactionType"
    );

    private final LeaveBalanceTransactionRepository repository;

    public LeaveBalanceTransactionService(LeaveBalanceTransactionRepository repository) {
        this.repository = repository;
    }

    public PageResponse<LeaveBalanceTransaction> list(Map<String, String> filters, Pageable pageable) {
        requirePrivileged();
        if (filters == null || pageable == null) throw new BadRequestException("Filters and pagination are required");
        QueryRequestGuard.validate(LeaveBalanceTransaction.class, filters, pageable);
        Specification<LeaveBalanceTransaction> specification = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            for (Map.Entry<String, String> entry : filters.entrySet()) {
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
        Page<LeaveBalanceTransaction> page = repository.findAll(specification, pageable);
        return PageResponse.of(page);
    }

    public LeaveBalanceTransaction get(UUID id) {
        requirePrivileged();
        if (id == null) throw new BadRequestException("ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("leave_balance_transactions not found: " + id));
    }

    /** Ledger entries expose every employee's balance movements: HR and Admin only. */
    private static void requirePrivileged() {
        if (!com.gesmio.platform.common.security.SecurityUtils.isPrivileged()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Leave balance ledger requires HR or Admin");
        }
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
