package com.gesmio.platform.support.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.support.entity.SupportCategory;
import com.gesmio.platform.support.repository.SupportCategoryRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SupportCategoryService {
    private static final Set<String> FILTERS = Set.of("code", "name", "isActive");
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private final SupportCategoryRepository repository;
    private final AuditService auditService;

    public SupportCategoryService(SupportCategoryRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<SupportCategory> list(Map<String, String> filters, Pageable pageable) {
        Map<String, String> safe = filters == null ? Map.of() : filters;
        QueryRequestGuard.validate(SupportCategory.class, safe, pageable);
        for (String key : safe.keySet()) {
            if (!RESERVED.contains(key) && !FILTERS.contains(key))
                throw new BadRequestException("Filtering by '" + key + "' is not supported");
        }
        Specification<SupportCategory> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            safe.forEach((key, value) -> {
                if (RESERVED.contains(key)) return;
                if (value == null || value.isBlank())
                    throw new BadRequestException("Filter '" + key + "' cannot be empty");
                switch (key) {
                    case "code" -> predicates.add(cb.equal(cb.upper(root.get("code")), value.trim().toUpperCase(Locale.ROOT)));
                    case "name" -> predicates.add(cb.like(cb.lower(root.get("name")), "%" + value.trim().toLowerCase(Locale.ROOT) + "%"));
                    case "isActive" -> {
                        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value))
                            throw new BadRequestException("isActive must be true or false");
                        predicates.add(cb.equal(root.get("isActive"), Boolean.valueOf(value)));
                    }
                    default -> throw new BadRequestException("Unsupported filter: " + key);
                }
            });
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<SupportCategory> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public SupportCategory get(UUID id) {
        if (id == null) throw new BadRequestException("Support category ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Support category not found: " + id));
    }

    public SupportCategory create(SupportCategory request) {
        if (request == null) throw new BadRequestException("Support category is required");
        String code = normalizeRequired(request.getCode(), "Category code");
        String name = normalizeRequired(request.getName(), "Category name");
        if (code.length() > 255 || name.length() > 255) throw new BadRequestException("Category code/name must not exceed 255 characters");
        if (repository.existsByCodeIgnoreCase(code)) throw new BadRequestException("Category code already exists");
        SupportCategory entity = new SupportCategory();
        entity.setCode(code);
        entity.setName(name);
        entity.setIsActive(request.getIsActive() == null ? Boolean.TRUE : request.getIsActive());
        SupportCategory saved = repository.save(entity);
        auditService.record("CREATE", "support_categories", saved.getId(), "SUCCESS");
        return saved;
    }

    public SupportCategory update(UUID id, SupportCategory patch) {
        if (patch == null) throw new BadRequestException("Support category update is required");
        SupportCategory entity = get(id);
        if (patch.getCode() != null) {
            String code = normalizeRequired(patch.getCode(), "Category code");
            if (code.length() > 255) throw new BadRequestException("Category code must not exceed 255 characters");
            if (!code.equalsIgnoreCase(entity.getCode()) && repository.existsByCodeIgnoreCaseAndIdNot(code, id))
                throw new BadRequestException("Category code already exists");
            entity.setCode(code);
        }
        if (patch.getName() != null) {
            String name = normalizeRequired(patch.getName(), "Category name");
            if (name.length() > 255) throw new BadRequestException("Category name must not exceed 255 characters");
            entity.setName(name);
        }
        if (patch.getIsActive() != null) entity.setIsActive(patch.getIsActive());
        SupportCategory saved = repository.save(entity);
        auditService.record("UPDATE", "support_categories", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        SupportCategory entity = get(id);
        repository.delete(entity);
        repository.flush();
        auditService.record("DELETE", "support_categories", id, "SUCCESS");
    }

    private String normalizeRequired(String value, String label) {
        if (value == null || value.isBlank()) throw new BadRequestException(label + " is required");
        return value.trim();
    }
}
