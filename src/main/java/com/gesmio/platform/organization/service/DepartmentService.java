package com.gesmio.platform.organization.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.organization.entity.Department;
import com.gesmio.platform.organization.repository.DepartmentRepository;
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
public class DepartmentService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS =
            Set.of("id", "name", "code", "parentDepartmentId");

    private final DepartmentRepository repository;
    private final AuditService auditService;

    public DepartmentService(DepartmentRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<Department> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) {
            throw new BadRequestException("Filters and pagination are required");
        }
        QueryRequestGuard.validate(Department.class, filters, pageable);

        Specification<Department> spec = (root, query, cb) -> {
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
                Object value = "id".equals(field) || "parentDepartmentId".equals(field)
                        ? parseUuid(field, raw)
                        : raw.trim();
                predicates.add(cb.equal(root.get(field), value));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Department> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public Department get(UUID id) {
        if (id == null) {
            throw new BadRequestException("Department ID is required");
        }
        return repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found: " + id));
    }

    public Department create(Department request) {
        if (request == null) {
            throw new BadRequestException("Department body is required");
        }

        String name = normalizeRequired(request.getName(), "Department name");
        String code = normalizeCode(request.getCode());
        validateLength(name, "Department name");
        validateCode(code);
        validateParent(request.getParentDepartmentId(), null);

        if (repository.existsByCodeIgnoreCase(code)) {
            throw new BadRequestException("Department code already exists: " + code);
        }

        Department entity = new Department();
        entity.setName(name);
        entity.setCode(code);
        entity.setParentDepartmentId(request.getParentDepartmentId());

        try {
            Department saved = repository.saveAndFlush(entity);
            auditService.record("CREATE", "departments", saved.getId(), "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new BadRequestException("Department code or parent reference conflicts with existing data");
        }
    }

    public Department update(UUID id, Department patch) {
        if (patch == null) {
            throw new BadRequestException("Department body is required");
        }
        Department existing = get(id);

        boolean changed = false;
        if (patch.getName() != null) {
            String name = normalizeRequired(patch.getName(), "Department name");
            validateLength(name, "Department name");
            existing.setName(name);
            changed = true;
        }
        if (patch.getCode() != null) {
            String code = normalizeCode(patch.getCode());
            validateCode(code);
            if (!code.equalsIgnoreCase(existing.getCode())
                    && repository.existsByCodeIgnoreCaseAndIdNot(code, id)) {
                throw new BadRequestException("Department code already exists: " + code);
            }
            existing.setCode(code);
            changed = true;
        }
        if (patch.getParentDepartmentId() != null) {
            validateParent(patch.getParentDepartmentId(), id);
            existing.setParentDepartmentId(patch.getParentDepartmentId());
            changed = true;
        }
        if (!changed) {
            throw new BadRequestException("At least one department field must be provided");
        }

        try {
            Department saved = repository.saveAndFlush(existing);
            auditService.record("UPDATE", "departments", id, "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new BadRequestException("Department update conflicts with existing data");
        }
    }

    public void delete(UUID id) {
        Department existing = get(id);
        if (repository.existsByParentDepartmentId(id)) {
            throw new BadRequestException("Cannot delete department because child departments exist");
        }
        if (repository.existsEmployeeAssignment(id)) {
            throw new BadRequestException("Cannot delete department because employees are assigned to it");
        }

        try {
            repository.delete(existing);
            repository.flush();
            auditService.record("DELETE", "departments", id, "SUCCESS");
        } catch (DataIntegrityViolationException ex) {
            throw new BadRequestException("Department is referenced by other records and cannot be deleted");
        }
    }

    private void validateParent(UUID parentId, UUID currentId) {
        if (parentId == null) {
            return;
        }
        if (parentId.equals(currentId)) {
            throw new BadRequestException("Department cannot be its own parent");
        }

        Department current = repository.findById(parentId)
                .orElseThrow(() -> new ResourceNotFoundException("Parent department not found: " + parentId));

        Set<UUID> visited = new java.util.HashSet<>();
        visited.add(parentId);
        while (current.getParentDepartmentId() != null) {
            UUID nextId = current.getParentDepartmentId();
            if (nextId.equals(currentId)) {
                throw new BadRequestException("Circular department hierarchy is not allowed");
            }
            if (!visited.add(nextId)) {
                throw new BadRequestException("Existing circular department hierarchy detected");
            }
            current = repository.findById(nextId)
                    .orElseThrow(() -> new BadRequestException("Department hierarchy contains a missing parent"));
        }
    }

    private static String normalizeRequired(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(field + " is required");
        }
        return value.trim();
    }

    private static String normalizeCode(String code) {
        return normalizeRequired(code, "Department code").toUpperCase(Locale.ROOT);
    }

    private static void validateLength(String value, String field) {
        if (value.length() > 255) {
            throw new BadRequestException(field + " must not exceed 255 characters");
        }
    }

    private static void validateCode(String code) {
        validateLength(code, "Department code");
        if (!code.matches("^[A-Z0-9_-]+$")) {
            throw new BadRequestException(
                    "Department code can contain only letters, numbers, underscores and hyphens");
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
