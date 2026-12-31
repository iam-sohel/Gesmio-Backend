package com.gesmio.platform.authorization.service;


import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.authorization.entity.UserRole;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.identity.repository.UserRepository;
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

/** Entity-specific CRUD implementation for UserRole. */
@Service
@Transactional
public class UserRoleService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of("userId", "roleId", "scopeType", "departmentId", "projectId", "revokedAt");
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
    private final UserRepository users;
    private final RoleRepository roles;

    public UserRoleService(UserRoleRepository repository, AuditService auditService,
                           SessionRepository sessions, UserRepository users, RoleRepository roles) {
        this.repository = repository;
        this.auditService = auditService;
        this.sessions = sessions;
        this.users = users;
        this.roles = roles;
    }

    @Transactional(readOnly = true)
    public PageResponse<UserRole> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(UserRole.class, filters, pageable);
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        Specification<UserRole> spec = (root, query, cb) -> {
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
        Page<UserRole> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public UserRole get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("user_roles not found: " + id));
    }

    public UserRole create(UserRole entity) {
        if (entity == null) throw new BadRequestException("User role is required");
        entity.setId(null);
        if (entity.getUserId() == null || entity.getRoleId() == null) throw new BadRequestException("User ID and role ID are required");
        if (!users.existsById(entity.getUserId())) throw new ResourceNotFoundException("User not found: " + entity.getUserId());
        if (!roles.existsById(entity.getRoleId())) throw new ResourceNotFoundException("Role not found: " + entity.getRoleId());
        if (repository.existsByUserIdAndRoleIdAndRevokedAtIsNull(entity.getUserId(), entity.getRoleId())) throw new BadRequestException("User already has this active role");
        entity.setScopeType(entity.getScopeType() == null ? "GLOBAL" : entity.getScopeType().trim().toUpperCase(java.util.Locale.ROOT));
        if (!Set.of("GLOBAL", "DEPARTMENT", "PROJECT").contains(entity.getScopeType())) throw new BadRequestException("Unsupported role scope");
        if ("DEPARTMENT".equals(entity.getScopeType()) && entity.getDepartmentId() == null) throw new BadRequestException("Department ID is required for department scope");
        if ("PROJECT".equals(entity.getScopeType()) && entity.getProjectId() == null) throw new BadRequestException("Project ID is required for project scope");
        entity.setAssignedBy(SecurityUtils.currentUserIdOrNull());
        UserRole saved = repository.save(entity);
        sessions.deleteByUserId(saved.getUserId());
        auditService.record("CREATE", "user_roles", saved.getId(), "SUCCESS");
        return saved;
    }

    public UserRole update(UUID id, UserRole patch) {
        if (patch == null) throw new BadRequestException("User role update is required");
        UserRole existing = get(id);
        UUID previousUserId = existing.getUserId();
        if (patch.getScopeType() != null) { String scope = patch.getScopeType().trim().toUpperCase(java.util.Locale.ROOT); if (!Set.of("GLOBAL", "DEPARTMENT", "PROJECT").contains(scope)) throw new BadRequestException("Unsupported role scope"); existing.setScopeType(scope); if (!"DEPARTMENT".equals(scope)) existing.setDepartmentId(null); if (!"PROJECT".equals(scope)) existing.setProjectId(null); }
        if (patch.getDepartmentId() != null) existing.setDepartmentId(patch.getDepartmentId());
        if (patch.getProjectId() != null) existing.setProjectId(patch.getProjectId());
        if (patch.getRevokedAt() != null) existing.setRevokedAt(patch.getRevokedAt());
        if ("DEPARTMENT".equals(existing.getScopeType()) && existing.getDepartmentId() == null) throw new BadRequestException("Department ID is required for department scope");
        if ("PROJECT".equals(existing.getScopeType()) && existing.getProjectId() == null) throw new BadRequestException("Project ID is required for project scope");
        UserRole saved = repository.save(existing);
        sessions.deleteByUserId(previousUserId);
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
