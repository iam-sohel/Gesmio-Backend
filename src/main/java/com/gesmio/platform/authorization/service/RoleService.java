package com.gesmio.platform.authorization.service;


import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.BusinessException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.authorization.entity.Role;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.authorization.repository.RolePermissionRepository;
import com.gesmio.platform.identity.repository.SessionRepository;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
    private static final Set<String> ALLOWED_FILTERS = Set.of("code", "name", "system");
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
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        Specification<Role> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) continue;
                if (!ALLOWED_FILTERS.contains(field)) throw new BadRequestException("Filtering by '" + field + "' is not supported");
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + field + "' cannot be empty");
                Path<?> path = root.get(field);
                predicates.add(cb.equal(path, convert(path.getJavaType(), field, raw.trim())));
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
        if (entity == null) throw new BadRequestException("Role is required");
        entity.setId(null);
        entity.setCode(requiredUpper(entity.getCode(), "Role code is required"));
        entity.setName(requiredText(entity.getName(), "Role name is required"));
        entity.setSystem(false);
        if (repository.findByCode(entity.getCode()).isPresent()) throw new BadRequestException("Role code already exists");
        Role saved = repository.save(entity);
        auditService.record("CREATE", "roles", saved.getId(), "SUCCESS");
        return saved;
    }

    public Role update(UUID id, Role patch) {
        if (patch == null) throw new BadRequestException("Role update is required");
        Role existing = get(id);
        if (Boolean.TRUE.equals(existing.getSystem()) && patch.getCode() != null && !patch.getCode().equalsIgnoreCase(existing.getCode())) throw new BusinessException("System role codes cannot be changed");
        if (patch.getCode() != null) { String code = requiredUpper(patch.getCode(), "Role code is required"); if (!code.equals(existing.getCode()) && repository.findByCode(code).isPresent()) throw new BadRequestException("Role code already exists"); existing.setCode(code); }
        if (patch.getName() != null) existing.setName(requiredText(patch.getName(), "Role name is required"));
        // System flag is intentionally immutable after creation.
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


    private static String requiredText(String value, String message) { if (value == null || value.isBlank()) throw new BadRequestException(message); return value.trim(); }
    private static String requiredUpper(String value, String message) { return requiredText(value, message).toUpperCase(java.util.Locale.ROOT); }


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
