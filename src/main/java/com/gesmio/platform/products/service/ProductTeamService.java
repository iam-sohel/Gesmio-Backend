package com.gesmio.platform.products.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ConflictException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.products.entity.ProductTeam;
import com.gesmio.platform.products.repository.ProductRepository;
import com.gesmio.platform.products.repository.ProductTeamRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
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
public class ProductTeamService {

    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private static final Set<String> FILTERS = Set.of("id", "productId", "employeeId", "teamRole", "joinedAt", "leftAt");

    private final ProductTeamRepository repository;
    private final ProductRepository products;
    private final EmployeeRepository employees;
    private final AuditService auditService;

    public ProductTeamService(ProductTeamRepository repository, ProductRepository products,
            EmployeeRepository employees, AuditService auditService) {
        this.repository = repository;
        this.products = products;
        this.employees = employees;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductTeam> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) throw new BadRequestException("Filters and pagination are required");
        QueryRequestGuard.validate(ProductTeam.class, filters, pageable);
        Specification<ProductTeam> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            for (var entry : filters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED.contains(field)) continue;
                if (!FILTERS.contains(field)) throw new BadRequestException("Filtering by '" + field + "' is not allowed");
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter value cannot be empty: " + field);
                Object value;
                try {
                    Class<?> type = root.get(field).getJavaType();
                    if (type == UUID.class) value = UUID.fromString(raw.trim());
                    else if (type == LocalDate.class) value = LocalDate.parse(raw.trim());
                    else value = raw.trim();
                } catch (RuntimeException ex) {
                    throw new BadRequestException("Invalid value for filter '" + field + "': " + raw);
                }
                predicates.add(cb.equal(root.get(field), value));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<ProductTeam> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public ProductTeam get(UUID id) {
        if (id == null) throw new BadRequestException("Product team ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Product team record not found: " + id));
    }

    public ProductTeam create(ProductTeam request) {
        if (request == null) throw new BadRequestException("Product team body is required");
        validateReferences(request.getProductId(), request.getEmployeeId());
        validateDates(request.getJoinedAt(), request.getLeftAt());
        if (request.getLeftAt() == null && repository.existsByProductIdAndEmployeeIdAndLeftAtIsNull(
                request.getProductId(), request.getEmployeeId()))
            throw new ConflictException("Employee is already an active member of this product team");

        ProductTeam entity = new ProductTeam();
        entity.setProductId(request.getProductId());
        entity.setEmployeeId(request.getEmployeeId());
        entity.setTeamRole(normalizeOptional(request.getTeamRole()));
        entity.setJoinedAt(request.getJoinedAt());
        entity.setLeftAt(request.getLeftAt());
        try {
            ProductTeam saved = repository.saveAndFlush(entity);
            auditService.record("CREATE", "product_teams", saved.getId(), "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Product team assignment conflicts with existing data");
        }
    }

    public ProductTeam update(UUID id, ProductTeam patch) {
        if (patch == null) throw new BadRequestException("Product team body is required");
        ProductTeam existing = get(id);
        UUID productId = patch.getProductId() != null ? patch.getProductId() : existing.getProductId();
        UUID employeeId = patch.getEmployeeId() != null ? patch.getEmployeeId() : existing.getEmployeeId();
        LocalDate joinedAt = patch.getJoinedAt() != null ? patch.getJoinedAt() : existing.getJoinedAt();
        LocalDate leftAt = patch.getLeftAt() != null ? patch.getLeftAt() : existing.getLeftAt();
        validateReferences(productId, employeeId);
        validateDates(joinedAt, leftAt);
        if (leftAt == null && repository.existsByProductIdAndEmployeeIdAndLeftAtIsNullAndIdNot(productId, employeeId, id))
            throw new ConflictException("Employee is already an active member of this product team");

        boolean changed = false;
        if (patch.getProductId() != null) { existing.setProductId(productId); changed = true; }
        if (patch.getEmployeeId() != null) { existing.setEmployeeId(employeeId); changed = true; }
        if (patch.getTeamRole() != null) { existing.setTeamRole(normalizeOptional(patch.getTeamRole())); changed = true; }
        if (patch.getJoinedAt() != null) { existing.setJoinedAt(joinedAt); changed = true; }
        if (patch.getLeftAt() != null) { existing.setLeftAt(leftAt); changed = true; }
        if (!changed) throw new BadRequestException("At least one product team field must be provided");
        try {
            ProductTeam saved = repository.saveAndFlush(existing);
            auditService.record("UPDATE", "product_teams", id, "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Product team update conflicts with existing data");
        }
    }

    public void delete(UUID id) {
        ProductTeam existing = get(id);
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "product_teams", id, "SUCCESS");
    }

    private void validateReferences(UUID productId, UUID employeeId) {
        if (productId == null) throw new BadRequestException("Product ID is required");
        if (employeeId == null) throw new BadRequestException("Employee ID is required");
        if (!products.existsById(productId)) throw new ResourceNotFoundException("Product not found: " + productId);
        if (!employees.existsById(employeeId)) throw new ResourceNotFoundException("Employee not found: " + employeeId);
    }

    private static void validateDates(LocalDate joinedAt, LocalDate leftAt) {
        if (joinedAt != null && leftAt != null && leftAt.isBefore(joinedAt))
            throw new BadRequestException("Left date cannot be before joined date");
    }

    private static String normalizeOptional(String value) {
        if (value == null) return null;
        String normalized = value.trim();
        if (normalized.length() > 255) throw new BadRequestException("Team role must not exceed 255 characters");
        return normalized.isEmpty() ? null : normalized;
    }
}
