package com.gesmio.platform.authorization.service;


import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.BusinessException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.common.security.EntityMutationGuard;
import com.gesmio.platform.authorization.entity.Role;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.authorization.repository.RolePermissionRepository;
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

/** Entity-specific CRUD implementation for Role. */
@Service
@Transactional
public class RoleService {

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

    private final RoleRepository repository;
    private final AuditService auditService;
    private final UserRoleRepository userRoles;
    private final RolePermissionRepository rolePermissions;
    private final SessionRepository sessions;

    public RoleService(RoleRepository repository, AuditService auditService,
                       UserRoleRepository userRoles, RolePermissionRepository rolePermissions,
                       SessionRepository sessions) {
        this.repository = repository;
        this.auditService = auditService;
        this.userRoles = userRoles;
        this.rolePermissions = rolePermissions;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    public PageResponse<Role> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(Role.class, filters, pageable);
        Specification<Role> spec = (root, query, cb) -> {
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
        Page<Role> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public Role get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("roles not found: " + id));
    }

    public Role create(Role entity) {
        UUID actor = SecurityUtils.currentUserIdOrNull();
        EntityMutationGuard.prepareForCreate(entity, actor);
        Role saved = repository.save(entity);
        auditService.record("CREATE", "roles", entityId(saved), "SUCCESS");
        return saved;
    }

    public Role update(UUID id, Role patch) {
        Role existing = get(id);
        if (Boolean.TRUE.equals(existing.getSystem())
                && patch.getCode() != null && !patch.getCode().equals(existing.getCode())) {
            throw new BusinessException("System role codes cannot be changed");
        }
        UUID actor = SecurityUtils.currentUserIdOrNull();
        EntityMutationGuard.copyMutableNonNullProperties(patch, existing, actor);
        Role saved = repository.save(existing);
        revokeRoleSessions(id);
        auditService.record("UPDATE", "roles", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        Role existing = get(id);
        if (Boolean.TRUE.equals(existing.getSystem())) {
            throw new BusinessException("System roles cannot be deleted");
        }
        if (userRoles.existsByRoleId(id) || rolePermissions.existsByRoleId(id)) {
            throw new BusinessException("Role is in use. Revoke its assignments and remove its permissions first.");
        }
        revokeRoleSessions(id);
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "roles", id, "SUCCESS");
    }

    private void revokeRoleSessions(UUID roleId) {
        List<UUID> userIds = userRoles.findByRoleIdAndRevokedAtIsNull(roleId).stream()
                .map(com.gesmio.platform.authorization.entity.UserRole::getUserId)
                .distinct().toList();
        if (!userIds.isEmpty()) {
            sessions.deleteByUserIdIn(userIds);
        }
    }

    private UUID entityId(Role entity) {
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
