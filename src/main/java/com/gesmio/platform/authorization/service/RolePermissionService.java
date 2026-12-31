package com.gesmio.platform.authorization.service;


import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.authorization.entity.RolePermission;
import com.gesmio.platform.authorization.repository.RolePermissionRepository;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.authorization.repository.PermissionRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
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

/** Entity-specific CRUD implementation for RolePermission. */
@Service
@Transactional
public class RolePermissionService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of("roleId", "permissionId");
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

    private final RolePermissionRepository repository;
    private final AuditService auditService;
    private final UserRoleRepository userRoles;
    private final SessionRepository sessions;
    private final RoleRepository roles;
    private final PermissionRepository permissions;

    public RolePermissionService(RolePermissionRepository repository, AuditService auditService,
                                 UserRoleRepository userRoles, SessionRepository sessions,
                                 RoleRepository roles, PermissionRepository permissions) {
        this.repository = repository;
        this.auditService = auditService;
        this.userRoles = userRoles;
        this.sessions = sessions;
        this.roles = roles;
        this.permissions = permissions;
    }

    @Transactional(readOnly = true)
    public PageResponse<RolePermission> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(RolePermission.class, filters, pageable);
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        Specification<RolePermission> spec = (root, query, cb) -> {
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
        Page<RolePermission> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public RolePermission get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("role_permissions not found: " + id));
    }

    public RolePermission create(RolePermission entity) {
        if (entity == null) throw new BadRequestException("Role permission is required");
        entity.setId(null);
        if (entity.getRoleId() == null || entity.getPermissionId() == null) throw new BadRequestException("Role ID and permission ID are required");
        if (!roles.existsById(entity.getRoleId())) throw new ResourceNotFoundException("Role not found: " + entity.getRoleId());
        if (!permissions.existsById(entity.getPermissionId())) throw new ResourceNotFoundException("Permission not found: " + entity.getPermissionId());
        if (repository.existsByRoleIdAndPermissionId(entity.getRoleId(), entity.getPermissionId())) throw new BadRequestException("Permission is already assigned to this role");
        RolePermission saved = repository.save(entity);
        revokeRoleSessions(saved.getRoleId());
        auditService.record("CREATE", "role_permissions", saved.getId(), "SUCCESS");
        return saved;
    }

    public RolePermission update(UUID id, RolePermission patch) {
        if (patch == null) throw new BadRequestException("Role permission update is required");
        RolePermission existing = get(id);
        UUID oldRoleId = existing.getRoleId();
        UUID roleId = patch.getRoleId() == null ? existing.getRoleId() : patch.getRoleId();
        UUID permissionId = patch.getPermissionId() == null ? existing.getPermissionId() : patch.getPermissionId();
        if (!roles.existsById(roleId)) throw new ResourceNotFoundException("Role not found: " + roleId);
        if (!permissions.existsById(permissionId)) throw new ResourceNotFoundException("Permission not found: " + permissionId);
        if (!roleId.equals(oldRoleId) || !permissionId.equals(existing.getPermissionId())) {
            if (repository.existsByRoleIdAndPermissionId(roleId, permissionId)) throw new BadRequestException("Permission is already assigned to this role");
            existing.setRoleId(roleId); existing.setPermissionId(permissionId);
        }
        RolePermission saved = repository.save(existing);
        revokeRoleSessions(oldRoleId);
        if (!oldRoleId.equals(saved.getRoleId())) revokeRoleSessions(saved.getRoleId());
        auditService.record("UPDATE", "role_permissions", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        RolePermission existing = get(id);
        UUID roleId = existing.getRoleId();
        repository.delete(existing);
        repository.flush();
        revokeRoleSessions(roleId);
        auditService.record("DELETE", "role_permissions", id, "SUCCESS");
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
