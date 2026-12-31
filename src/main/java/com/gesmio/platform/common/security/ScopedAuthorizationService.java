package com.gesmio.platform.common.security;

import com.gesmio.platform.authorization.entity.UserRole;
import com.gesmio.platform.authorization.repository.PermissionRepository;
import com.gesmio.platform.authorization.repository.RolePermissionRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Evaluates database-backed scoped role assignments; scoped roles are deliberately not JWT-global authorities. */
@Service
public class ScopedAuthorizationService {
    private final UserRoleRepository userRoles;
    private final PermissionRepository permissions;
    private final RolePermissionRepository rolePermissions;

    public ScopedAuthorizationService(UserRoleRepository userRoles, PermissionRepository permissions,
                                      RolePermissionRepository rolePermissions) {
        this.userRoles = userRoles;
        this.permissions = permissions;
        this.rolePermissions = rolePermissions;
    }

    public boolean hasPermission(String scopeType, UUID scopeId, String permissionCode) {
        if (scopeId == null || permissionCode == null || permissionCode.isBlank()) return false;
        var permission = permissions.findByCode(permissionCode.trim().toUpperCase(Locale.ROOT));
        if (permission.isEmpty()) return false;
        UUID userId = SecurityUtils.currentUserId();
        return userRoles.findByUserIdAndRevokedAtIsNull(userId).stream()
                .filter(ur -> scopeType.equalsIgnoreCase(ur.getScopeType()))
                .filter(ur -> matchesScope(ur, scopeType, scopeId))
                .anyMatch(ur -> rolePermissions.existsByRoleIdAndPermissionId(ur.getRoleId(), permission.get().getId()));
    }

    public java.util.Set<UUID> allowedScopeIds(String scopeType, String permissionCode) {
        var permission = permissions.findByCode(permissionCode.trim().toUpperCase(Locale.ROOT));
        if (permission.isEmpty()) return java.util.Set.of();
        return userRoles.findByUserIdAndRevokedAtIsNull(SecurityUtils.currentUserId()).stream()
                .filter(ur -> scopeType.equalsIgnoreCase(ur.getScopeType()))
                .filter(ur -> rolePermissions.existsByRoleIdAndPermissionId(ur.getRoleId(), permission.get().getId()))
                .map(ur -> "PROJECT".equalsIgnoreCase(scopeType) ? ur.getProjectId() : ur.getDepartmentId())
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
    }

    private boolean matchesScope(UserRole assignment, String scopeType, UUID scopeId) {
        if ("PROJECT".equalsIgnoreCase(scopeType)) return scopeId.equals(assignment.getProjectId());
        if ("DEPARTMENT".equalsIgnoreCase(scopeType)) return scopeId.equals(assignment.getDepartmentId());
        return false;
    }
}
