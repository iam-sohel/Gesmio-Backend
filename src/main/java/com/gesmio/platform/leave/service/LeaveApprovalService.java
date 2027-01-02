package com.gesmio.platform.leave.service;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.service.EmployeeScopeService;
import com.gesmio.platform.leave.entity.LeaveApproval;
import com.gesmio.platform.leave.entity.LeaveRequest;
import com.gesmio.platform.leave.repository.LeaveApprovalRepository;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approval history. HR/Admin see organization-wide history on the HR/Admin endpoint;
 * managers receive direct-report request history through the manager-scoped endpoint;
 * ordinary callers see only their own approval actions.
 */
@Service
@Transactional(readOnly = true)
public class LeaveApprovalService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "leaveRequestId",
            "approverUserId",
            "approvalLevel",
            "decision"
    );

    private final LeaveApprovalRepository repository;
    private final EmployeeScopeService employeeScope;

    public LeaveApprovalService(LeaveApprovalRepository repository, EmployeeScopeService employeeScope) {
        this.repository = repository;
        this.employeeScope = employeeScope;
    }

    public PageResponse<LeaveApproval> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) throw new BadRequestException("Filters and pagination are required");
        QueryRequestGuard.validate(LeaveApproval.class, filters, pageable);
        final UUID ownUserId = SecurityUtils.isPrivileged() ? null : requireCurrentUser();
        Specification<LeaveApproval> specification = (root, query, cb) -> {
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
            if (ownUserId != null) {
                predicates.add(cb.equal(root.get("approverUserId"), ownUserId));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<LeaveApproval> page = repository.findAll(specification, pageable);
        return PageResponse.of(page);
    }

    /** Approval history for requests owned by the caller's authorized direct reports. */
    public PageResponse<LeaveApproval> teamHistory(Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        if (SecurityUtils.isPrivileged()) {
            return PageResponse.of(repository.findAll(pageable));
        }
        Set<UUID> reports = employeeScope.currentDirectReportIds();
        if (reports.isEmpty()) return PageResponse.of(Page.empty(pageable));
        Specification<LeaveApproval> spec = (root, query, cb) -> {
            Subquery<UUID> requestIds = query.subquery(UUID.class);
            Root<LeaveRequest> request = requestIds.from(LeaveRequest.class);
            requestIds.select(request.<UUID>get("id"))
                    .where(request.get("employeeId").in(reports));
            return root.get("leaveRequestId").in(requestIds);
        };
        return PageResponse.of(repository.findAll(spec, pageable));
    }

    public LeaveApproval get(UUID id) {
        if (id == null) throw new BadRequestException("ID is required");
        LeaveApproval approval = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("leave_approvals not found: " + id));
        if (!SecurityUtils.isPrivileged() && !requireCurrentUser().equals(approval.getApproverUserId())) {
            throw new ResourceNotFoundException("leave_approvals not found: " + id);
        }
        return approval;
    }

    private static UUID requireCurrentUser() {
        UUID userId = SecurityUtils.currentUserIdOrNull();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user is required");
        }
        return userId;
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
