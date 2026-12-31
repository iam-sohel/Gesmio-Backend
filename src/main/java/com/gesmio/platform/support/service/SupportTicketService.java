package com.gesmio.platform.support.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.support.entity.SupportTicket;
import com.gesmio.platform.support.repository.SupportTicketRepository;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.beans.PropertyDescriptor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Entity-specific CRUD implementation for SupportTicket. */
@Service
@Transactional
public class SupportTicketService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    // Server-managed and credential/security fields are never client-updateable through generic entity binding.
    private static final Set<String> NEVER_COPIED = Set.of(
            "class", "id", "createdAt", "createdBy", "updatedAt", "updatedBy",
            "passwordHash", "tokenHash", "secret", "secretKey", "recoveryCodes",
            "mfaSecret", "resetToken", "verifiedAt", "approvedBy", "approvedAt",
            "uploadedBy", "grantedBy", "revokedAt"
    );
    private static final List<String> AUTO_USER_PROPS = List.of(
            "createdBy", "uploadedBy", "assignedBy", "grantedBy", "requestedBy", "authorUserId", "updatedBy"
    );

    private final SupportTicketRepository repository;
    private final AuditService auditService;

    public SupportTicketService(SupportTicketRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<SupportTicket> list(Map<String, String> filters, Pageable pageable) {
        Specification<SupportTicket> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Map.Entry<String, String> entry : filters.entrySet()) {
                if (RESERVED_PARAMS.contains(entry.getKey())) continue;
                Path<Object> path;
                try { path = root.get(entry.getKey()); }
                catch (IllegalArgumentException ex) { throw new BadRequestException("Unknown filter field: " + entry.getKey()); }
                predicates.add(cb.equal(path, convert(path.getJavaType(), entry.getKey(), entry.getValue())));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<SupportTicket> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public SupportTicket get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("support_tickets not found: " + id));
    }

    public SupportTicket create(SupportTicket entity) {
        BeanWrapper bean = new BeanWrapperImpl(entity);
        if (bean.isWritableProperty("id")) bean.setPropertyValue("id", null);
        UUID actor = SecurityUtils.currentUserIdOrNull();
        if (actor != null) for (String property : AUTO_USER_PROPS) {
            if (bean.isWritableProperty(property) && bean.getPropertyValue(property) == null)
                bean.setPropertyValue(property, actor);
        }
        SupportTicket saved = repository.save(entity);
        auditService.record("CREATE", "support_tickets", entityId(saved), "SUCCESS");
        return saved;
    }

    public SupportTicket update(UUID id, SupportTicket patch) {
        SupportTicket existing = get(id);
        BeanWrapper source = new BeanWrapperImpl(patch);
        BeanWrapper target = new BeanWrapperImpl(existing);
        for (PropertyDescriptor descriptor : source.getPropertyDescriptors()) {
            String name = descriptor.getName();
            if (NEVER_COPIED.contains(name) || !source.isReadableProperty(name) || !target.isWritableProperty(name)) continue;
            Object value = source.getPropertyValue(name);
            if (value != null) target.setPropertyValue(name, value);
        }
        UUID actor = SecurityUtils.currentUserIdOrNull();
        if (actor != null && target.isWritableProperty("updatedBy")) target.setPropertyValue("updatedBy", actor);
        SupportTicket saved = repository.save(existing);
        auditService.record("UPDATE", "support_tickets", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        SupportTicket existing = get(id);
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "support_tickets", id, "SUCCESS");
    }

    private UUID entityId(SupportTicket entity) {
        Object id = new BeanWrapperImpl(entity).getPropertyValue("id");
        return (UUID) id;
    }

    private static Object convert(Class<?> target, String field, String raw) {
        try {
            if (target == String.class) return raw;
            if (target == UUID.class) return UUID.fromString(raw);
            if (target == Boolean.class || target == boolean.class) {
                if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw))
                    throw new IllegalArgumentException("Expected true or false");
                return Boolean.valueOf(raw);
            }
            if (target == Integer.class || target == int.class) return Integer.valueOf(raw);
            if (target == Long.class || target == long.class) return Long.valueOf(raw);
            if (target == BigDecimal.class) return new BigDecimal(raw);
            if (target == LocalDate.class) return LocalDate.parse(raw);
            if (target == Instant.class) return Instant.parse(raw);
        } catch (RuntimeException ex) {
            throw new BadRequestException("Invalid value for filter '" + field + "': " + raw);
        }
        throw new BadRequestException("Filtering by '" + field + "' is not supported");
    }
}
