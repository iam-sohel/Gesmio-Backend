package com.gesmio.platform.products.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ConflictException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.products.entity.Product;
import com.gesmio.platform.products.repository.ProductRepository;
import com.gesmio.platform.products.repository.ProductTeamRepository;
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
public class ProductService {

    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private static final Set<String> FILTERS = Set.of("id", "code", "name", "status", "ownerEmployeeId", "createdBy");

    private final ProductRepository repository;
    private final EmployeeRepository employees;
    private final ProductTeamRepository productTeams;
    private final AuditService auditService;

    public ProductService(ProductRepository repository, EmployeeRepository employees,
            ProductTeamRepository productTeams, AuditService auditService) {
        this.repository = repository;
        this.employees = employees;
        this.productTeams = productTeams;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<Product> list(Map<String, String> filters, Pageable pageable) {
        if (filters == null || pageable == null) throw new BadRequestException("Filters and pagination are required");
        QueryRequestGuard.validate(Product.class, filters, pageable);
        Specification<Product> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            for (var entry : filters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED.contains(field)) continue;
                if (!FILTERS.contains(field)) throw new BadRequestException("Filtering by '" + field + "' is not allowed");
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter value cannot be empty: " + field);
                Object value = ("id".equals(field) || "ownerEmployeeId".equals(field) || "createdBy".equals(field))
                        ? parseUuid(field, raw) : raw.trim();
                predicates.add(cb.equal(root.get(field), value));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<Product> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public Product get(UUID id) {
        if (id == null) throw new BadRequestException("Product ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
    }

    public Product create(Product request) {
        if (request == null) throw new BadRequestException("Product body is required");
        String code = normalize(request.getCode(), "Product code");
        String name = normalize(request.getName(), "Product name");
        String status = normalize(request.getStatus() == null ? "ACTIVE" : request.getStatus(), "Product status");
        validateLength(code, "Product code");
        validateLength(name, "Product name");
        validateLength(status, "Product status");
        if (repository.existsByCodeIgnoreCase(code)) throw new ConflictException("Product code already exists: " + code);
        validateOwner(request.getOwnerEmployeeId());
        if (!SecurityUtils.isPrivileged() && request.getOwnerEmployeeId() != null) {
            UUID currentEmployeeId = employees.findByUserId(SecurityUtils.currentUserId())
                    .map(com.gesmio.platform.employees.entity.Employee::getId)
                    .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException(
                            "An employee profile is required to create products"));
            if (!currentEmployeeId.equals(request.getOwnerEmployeeId())) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "You cannot assign product ownership to another employee");
            }
        }

        Product entity = new Product();
        entity.setCode(code);
        entity.setName(name);
        entity.setDescription(request.getDescription());
        entity.setStatus(status.toUpperCase(Locale.ROOT));
        entity.setOwnerEmployeeId(request.getOwnerEmployeeId());
        entity.setCreatedBy(SecurityUtils.currentUserIdOrNull());
        try {
            Product saved = repository.saveAndFlush(entity);
            auditService.record("CREATE", "products", saved.getId(), "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Product code or owner reference conflicts with existing data");
        }
    }

    public Product update(UUID id, Product patch) {
        if (patch == null) throw new BadRequestException("Product body is required");
        Product existing = get(id);
        enforceProductManageAccess(existing);
        boolean changed = false;
        if (patch.getCode() != null) {
            String code = normalize(patch.getCode(), "Product code");
            validateLength(code, "Product code");
            if (!code.equalsIgnoreCase(existing.getCode()) && repository.existsByCodeIgnoreCaseAndIdNot(code, id))
                throw new ConflictException("Product code already exists: " + code);
            existing.setCode(code);
            changed = true;
        }
        if (patch.getName() != null) {
            String name = normalize(patch.getName(), "Product name");
            validateLength(name, "Product name");
            existing.setName(name);
            changed = true;
        }
        if (patch.getDescription() != null) {
            existing.setDescription(patch.getDescription());
            changed = true;
        }
        if (patch.getStatus() != null) {
            String status = normalize(patch.getStatus(), "Product status");
            validateLength(status, "Product status");
            existing.setStatus(status.toUpperCase(Locale.ROOT));
            changed = true;
        }
        if (patch.getOwnerEmployeeId() != null) {
            validateOwner(patch.getOwnerEmployeeId());
            if (!SecurityUtils.isPrivileged()) {
                UUID currentEmployeeId = employees.findByUserId(SecurityUtils.currentUserId())
                        .map(com.gesmio.platform.employees.entity.Employee::getId)
                        .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException(
                                "An employee profile is required to update product ownership"));
                if (!currentEmployeeId.equals(patch.getOwnerEmployeeId())) {
                    throw new org.springframework.security.access.AccessDeniedException(
                            "You cannot assign product ownership to another employee");
                }
            }
            existing.setOwnerEmployeeId(patch.getOwnerEmployeeId());
            changed = true;
        }
        if (!changed) throw new BadRequestException("At least one product field must be provided");
        try {
            Product saved = repository.saveAndFlush(existing);
            auditService.record("UPDATE", "products", id, "SUCCESS");
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Product update conflicts with existing data");
        }
    }

    public void delete(UUID id) {
        Product existing = get(id);
        enforceProductManageAccess(existing);
        if (productTeams.existsByProductId(id)) {
            throw new ConflictException("Product has team assignment history and cannot be deleted");
        }
        try {
            repository.delete(existing);
            repository.flush();
            auditService.record("DELETE", "products", id, "SUCCESS");
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Product is referenced by product team records and cannot be deleted");
        }
    }

    private void enforceProductManageAccess(Product product) {
        if (SecurityUtils.isPrivileged()) return;
        UUID userId = SecurityUtils.currentUserId();
        var employee = employees.findByUserId(userId)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException(
                        "An employee profile is required to manage products"));
        UUID employeeId = employee.getId();
        boolean owner = employeeId.equals(product.getOwnerEmployeeId());
        boolean creator = userId.equals(product.getCreatedBy());
        boolean activeTeamMember = productTeams.existsByProductIdAndEmployeeIdAndLeftAtIsNull(
                product.getId(), employeeId);
        if (!owner && !creator && !activeTeamMember) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "You are not authorized to modify this product");
        }
    }

    private void validateOwner(UUID employeeId) {
        if (employeeId != null && !employees.existsById(employeeId))
            throw new ResourceNotFoundException("Owner employee not found: " + employeeId);
    }

    private static String normalize(String value, String field) {
        if (value == null || value.isBlank()) throw new BadRequestException(field + " is required");
        return value.trim();
    }

    private static void validateLength(String value, String field) {
        if (value.length() > 255) throw new BadRequestException(field + " must not exceed 255 characters");
    }

    private static UUID parseUuid(String field, String raw) {
        try { return UUID.fromString(raw.trim()); }
        catch (IllegalArgumentException ex) { throw new BadRequestException("Invalid UUID for filter '" + field + "'"); }
    }
}
