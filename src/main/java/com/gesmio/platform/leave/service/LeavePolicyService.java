package com.gesmio.platform.leave.service;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.leave.entity.LeavePolicy;
import com.gesmio.platform.leave.dto.LeaveDtos.LeavePolicyRequest;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.ConflictException;
import com.gesmio.platform.leave.repository.LeavePolicyRepository;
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
public class LeavePolicyService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "code",
            "name",
            "isActive"
    );

    private final LeavePolicyRepository repository;
    private final AuditService auditService;

    public LeavePolicyService(LeavePolicyRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional
    public LeavePolicy create(LeavePolicyRequest request) {
        validatePolicyRequest(request);
        String code = request.code().trim();
        if (repository.existsByCodeIgnoreCase(code)) throw new ConflictException("Leave policy code already exists");
        LeavePolicy policy = new LeavePolicy();
        apply(policy, request);
        LeavePolicy saved = repository.save(policy);
        auditService.record("LEAVE_POLICY_CREATE", "leave_policies", saved.getId(), "SUCCESS");
        return saved;
    }

    @Transactional
    public LeavePolicy update(UUID id, LeavePolicyRequest request) {
        validatePolicyRequest(request);
        LeavePolicy policy = get(id);
        String code = request.code().trim();
        if (repository.existsByCodeIgnoreCaseAndIdNot(code, id)) throw new ConflictException("Leave policy code already exists");
        apply(policy, request);
        LeavePolicy saved = repository.save(policy);
        auditService.record("LEAVE_POLICY_UPDATE", "leave_policies", saved.getId(), "SUCCESS");
        return saved;
    }

    @Transactional
    public void deactivate(UUID id) {
        LeavePolicy policy = get(id);
        if (Boolean.FALSE.equals(policy.getIsActive())) return;
        policy.setIsActive(false);
        repository.save(policy);
        auditService.record("LEAVE_POLICY_DEACTIVATE", "leave_policies", id, "SUCCESS");
    }

    private static void validatePolicyRequest(LeavePolicyRequest request) {
        if (request == null || request.code() == null || request.code().isBlank()
                || request.name() == null || request.name().isBlank()
                || request.annualEntitlement() == null || request.annualEntitlement().signum() < 0
                || request.isPaid() == null || request.isActive() == null) {
            throw new BadRequestException("Valid leave policy details are required");
        }
    }

    private static void apply(LeavePolicy policy, LeavePolicyRequest request) {
        policy.setCode(request.code().trim().toUpperCase(java.util.Locale.ROOT));
        policy.setName(request.name().trim());
        policy.setAnnualEntitlement(request.annualEntitlement());
        policy.setIsPaid(request.isPaid());
        policy.setIsActive(request.isActive());
    }

    public PageResponse<LeavePolicy> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) throw new BadRequestException("Filters and pagination are required");
        QueryRequestGuard.validate(LeavePolicy.class, filters, pageable);
        Specification<LeavePolicy> specification = (root, query, cb) -> {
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
        Page<LeavePolicy> page = repository.findAll(specification, pageable);
        return PageResponse.of(page);
    }

    public LeavePolicy get(UUID id) {
        if (id == null) throw new BadRequestException("ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("leave_policies not found: " + id));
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
