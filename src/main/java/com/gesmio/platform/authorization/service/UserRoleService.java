package com.gesmio.platform.authorization.service;


import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.common.security.EntityMutationGuard;
import com.gesmio.platform.authorization.entity.UserRole;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.identity.repository.SessionRepository;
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

/** Entity-specific CRUD implementation for UserRole. */
@Service
@Transactional
public class UserRoleService {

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

    private final UserRoleRepository repository;
    private final AuditService auditService;
    private final SessionRepository sessions;

    public UserRoleService(UserRoleRepository repository, AuditService auditService,
                           SessionRepository sessions) {
        this.repository = repository;
        this.auditService = auditService;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    public PageResponse<UserRole> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(UserRole.class, filters, pageable);
        Specification<UserRole> spec = (root, query, cb) -> {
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
        Page<UserRole> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public UserRole get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("user_roles not found: " + id));
    }

    public UserRole create(UserRole entity) {
        UUID actor = SecurityUtils.currentUserIdOrNull();
        EntityMutationGuard.prepareForCreate(entity, actor);
        UserRole saved = repository.save(entity);
        sessions.deleteByUserId(saved.getUserId());
        auditService.record("CREATE", "user_roles", entityId(saved), "SUCCESS");
        return saved;
    }

    public UserRole update(UUID id, UserRole patch) {
        UserRole existing = get(id);
        UUID previousUserId = existing.getUserId();
        UUID actor = SecurityUtils.currentUserIdOrNull();
        EntityMutationGuard.copyMutableNonNullProperties(patch, existing, actor);
        UserRole saved = repository.save(existing);
        sessions.deleteByUserId(previousUserId);
        if (!previousUserId.equals(saved.getUserId())) {
            sessions.deleteByUserId(saved.getUserId());
        }
        auditService.record("UPDATE", "user_roles", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        UserRole existing = get(id);
        UUID affectedUserId = existing.getUserId();
        repository.delete(existing);
        repository.flush();
        sessions.deleteByUserId(affectedUserId);
        auditService.record("DELETE", "user_roles", id, "SUCCESS");
    }

    private UUID entityId(UserRole entity) {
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
