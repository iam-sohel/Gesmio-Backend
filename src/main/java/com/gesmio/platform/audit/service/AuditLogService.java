package com.gesmio.platform.audit.service;

import com.gesmio.platform.audit.entity.AuditLog;
import com.gesmio.platform.audit.repository.AuditLogRepository;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import jakarta.persistence.criteria.Predicate;
import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only query service for audit logs.
 *
 * Audit records are append-only: business code writes them through AuditService.
 * This service deliberately exposes no create, update, or delete operations.
 */
@Service
@Transactional(readOnly = true)
public class AuditLogService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> FILTER_FIELDS = Set.of(
            "actorUserId", "action", "entityType", "entityId",
            "outcome", "requestId", "ipAddress", "createdAt");

    private final AuditLogRepository repository;

    public AuditLogService(AuditLogRepository repository) {
        this.repository = repository;
    }

    public PageResponse<AuditLog> list(Map<String, String> filters, Pageable pageable) {
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        QueryRequestGuard.validate(AuditLog.class, safeFilters, pageable);

        for (String field : safeFilters.keySet()) {
            if (!RESERVED_PARAMS.contains(field) && !FILTER_FIELDS.contains(field)) {
                throw new BadRequestException("Filtering by '" + field + "' is not supported");
            }
        }

        Specification<AuditLog> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) {
                    continue;
                }

                String value = entry.getValue();
                if (value == null || value.isBlank()) {
                    throw new BadRequestException("Filter '" + field + "' cannot be empty");
                }
                value = value.trim();

                switch (field) {
                    case "actorUserId" -> predicates.add(
                            cb.equal(root.get("actorUserId"), parseUuid(field, value)));
                    case "entityId" -> predicates.add(
                            cb.equal(root.get("entityId"), parseUuid(field, value)));
                    case "action" -> predicates.add(
                            cb.equal(cb.upper(root.get("action")), value.toUpperCase(Locale.ROOT)));
                    case "entityType" -> predicates.add(
                            cb.equal(cb.upper(root.get("entityType")), value.toUpperCase(Locale.ROOT)));
                    case "outcome" -> predicates.add(
                            cb.equal(cb.upper(root.get("outcome")), value.toUpperCase(Locale.ROOT)));
                    case "requestId" -> predicates.add(cb.equal(root.get("requestId"), value));
                    case "ipAddress" -> predicates.add(
                            cb.equal(root.get("ipAddress"), parseAddress(value)));
                    case "createdAt" -> predicates.add(
                            cb.equal(root.get("createdAt"), parseInstant(field, value)));
                    default -> throw new BadRequestException("Unsupported audit filter: " + field);
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<AuditLog> page = repository.findAll(specification, pageable);
        return PageResponse.of(page);
    }

    public AuditLog get(UUID id) {
        if (id == null) {
            throw new BadRequestException("Audit log ID is required");
        }
        return repository.findById(id).orElseThrow(
                () -> new ResourceNotFoundException("Audit log not found: " + id));
    }

    private UUID parseUuid(String field, String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Filter '" + field + "' must be a valid UUID");
        }
    }

    private Instant parseInstant(String field, String value) {
        try {
            return Instant.parse(value);
        } catch (RuntimeException ex) {
            throw new BadRequestException("Filter '" + field + "' must be an ISO-8601 instant");
        }
    }

    private InetAddress parseAddress(String value) {
        // Accept numeric IPv4/IPv6 only; do not perform DNS lookups on user input.
        if (!value.matches("[0-9a-fA-F:.]+")) {
            throw new BadRequestException("Filter 'ipAddress' must be a numeric IP address");
        }
        try {
            return InetAddress.getByName(value);
        } catch (Exception ex) {
            throw new BadRequestException("Filter 'ipAddress' is invalid");
        }
    }
}
