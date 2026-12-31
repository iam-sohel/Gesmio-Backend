package com.gesmio.platform.organization.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.organization.entity.Designation;
import com.gesmio.platform.organization.repository.DesignationRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class DesignationService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of("id", "title", "code");

    private final DesignationRepository repository;
    private final AuditService auditService;

    public DesignationService(DesignationRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<Designation> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) {
            throw new BadRequestException("Filters and pagination are required");
        }
        QueryRequestGuard.validate(Designation.class, filters, pageable);

        Specification<Designation> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            for (Map.Entry<String, String> entry : filters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) {
                    continue;
                }
                if (!ALLOWED_FILTERS.contains(field)) {
                    throw new BadRequestException("Filtering by '" + field + "' is not allowed");
                }
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) {
                    throw new BadRequestException("Filter value cannot be empty: " + field);
                }
                Object value = "id".equals(field)
                        ? parseUuid(field, raw)
                        : raw.trim();
                predicates.add(cb.equal(root.get(field), value));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Designation> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public Designation get(UUID id) {
        if (id == null) {
            throw new BadRequestException("Designation ID is required");
        }
        return repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Designation not found: " + id));
    }

    public Designation create(Designation request) {
        if (request == null) {
            throw new BadRequestException("Designation body is required");
        }

        String title = normalizeRequired(request.getTitle(), "Designation title");
        String code = normalizeCode(request.getCode());
        validateLength(title, "Designation title");
        validateCode(code);

        if (repository.existsByCodeIgnoreCase(code)) {
            throw new BadRequestException("Designation code already exists: " + code);
        }

        Designation entity = new Designation();
        entity.setTitle(title);
        entity.setCode(code);

        try {
            Designation saved = repository.saveAndFlush(entity);
            auditService.record("CREATE", "designations", saved.getId(), "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new BadRequestException("Designation code already exists or conflicts with existing data");
        }
    }

    public Designation update(UUID id, Designation patch) {
        if (patch == null) {
            throw new BadRequestException("Designation body is required");
        }
        Designation existing = get(id);
        boolean changed = false;

        if (patch.getTitle() != null) {
            String title = normalizeRequired(patch.getTitle(), "Designation title");
            validateLength(title, "Designation title");
            existing.setTitle(title);
            changed = true;
        }
        if (patch.getCode() != null) {
            String code = normalizeCode(patch.getCode());
            validateCode(code);
            if (!code.equalsIgnoreCase(existing.getCode())
                    && repository.existsByCodeIgnoreCaseAndIdNot(code, id)) {
                throw new BadRequestException("Designation code already exists: " + code);
            }
            existing.setCode(code);
            changed = true;
        }
        if (!changed) {
            throw new BadRequestException("At least one designation field must be provided");
        }

        try {
            Designation saved = repository.saveAndFlush(existing);
            auditService.record("UPDATE", "designations", id, "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new BadRequestException("Designation update conflicts with existing data");
        }
    }

    public void delete(UUID id) {
        Designation existing = get(id);
        if (repository.existsEmployeeAssignment(id)) {
            throw new BadRequestException("Cannot delete designation because employees are assigned to it");
        }

        try {
            repository.delete(existing);
            repository.flush();
            auditService.record("DELETE", "designations", id, "SUCCESS");
        } catch (DataIntegrityViolationException ex) {
            throw new BadRequestException("Designation is referenced by other records and cannot be deleted");
        }
    }

    private static String normalizeRequired(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(field + " is required");
        }
        return value.trim();
    }

    private static String normalizeCode(String code) {
        return normalizeRequired(code, "Designation code").toUpperCase(Locale.ROOT);
    }

    private static void validateLength(String value, String field) {
        if (value.length() > 255) {
            throw new BadRequestException(field + " must not exceed 255 characters");
        }
    }

    private static void validateCode(String code) {
        validateLength(code, "Designation code");
        if (!code.matches("^[A-Z0-9_-]+$")) {
            throw new BadRequestException(
                    "Designation code can contain only letters, numbers, underscores and hyphens");
        }
    }

    private static UUID parseUuid(String field, String raw) {
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Invalid UUID for filter '" + field + "': " + raw);
        }
    }
}
