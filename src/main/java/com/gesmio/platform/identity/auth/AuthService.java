package com.gesmio.platform.identity.auth;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.authorization.entity.Permission;
import com.gesmio.platform.authorization.entity.Role;
import com.gesmio.platform.authorization.entity.RolePermission;
import com.gesmio.platform.authorization.entity.UserRole;
import com.gesmio.platform.authorization.repository.PermissionRepository;
import com.gesmio.platform.authorization.repository.RolePermissionRepository;
import com.gesmio.platform.authorization.repository.RoleRepository;
import com.gesmio.platform.authorization.repository.UserRoleRepository;
import com.gesmio.platform.common.exception.BusinessException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.identity.entity.Session;
import com.gesmio.platform.identity.entity.User;
import com.gesmio.platform.identity.repository.SessionRepository;
import com.gesmio.platform.identity.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    public record LoginResult(String accessToken, String tokenType, Instant expiresAt, Profile user, boolean mfaRequired) {
    }

    public record Profile(UUID userId, String email, Set<String> roles, Set<String> permissions,
                          UUID employeeId, String employeeCode, UUID departmentId) {
    }

    private final UserRepository users;
    private final UserRoleRepository userRoles;
    private final RoleRepository roles;
    private final RolePermissionRepository rolePermissions;
    private final PermissionRepository permissions;
    private final EmployeeRepository employees;
    private final SessionRepository sessions;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AuditService audit;
    private final MfaService mfaService;

    public AuthService(UserRepository users, UserRoleRepository userRoles, RoleRepository roles,
                       RolePermissionRepository rolePermissions, PermissionRepository permissions,
                       EmployeeRepository employees, SessionRepository sessions, PasswordEncoder encoder,
                       JwtService jwt, AuditService audit, MfaService mfaService) {
        this.users = users;
        this.userRoles = userRoles;
        this.roles = roles;
        this.rolePermissions = rolePermissions;
        this.permissions = permissions;
        this.employees = employees;
        this.sessions = sessions;
        this.encoder = encoder;
        this.jwt = jwt;
        this.audit = audit;
        this.mfaService = mfaService;
    }

    @Transactional
    public LoginResult login(String email, String password) {
        return login(email, password, null);
    }

    @Transactional
    public LoginResult login(String email, String password, String mfaCode) {
        Optional<User> found = users.findByEmailIgnoreCase(email.trim());
        if (found.isEmpty() || !encoder.matches(password, found.get().getPasswordHash())) {
            audit.recordIndependent("LOGIN", "users", found.map(User::getId).orElse(null), "FAILURE",
                    found.map(User::getId).orElse(null));
            throw new BadCredentialsException("Invalid email or password");
        }
        User user = found.get();
        if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            audit.recordIndependent("LOGIN", "users", user.getId(), "DENIED_INACTIVE", user.getId());
            // Keep the public response identical to invalid credentials to prevent account enumeration.
            throw new BadCredentialsException("Invalid email or password");
        }
        Profile profile = profile(user);
        if (mfaService.isEnabled(user.getId())) {
            if (mfaCode == null || mfaCode.isBlank()) {
                return new LoginResult(null, "Bearer", null, null, true);
            }
            if (!mfaService.verifyLoginCode(user.getId(), mfaCode)) {
                audit.recordIndependent("LOGIN_MFA", "users", user.getId(), "FAILURE", user.getId());
                throw new BadCredentialsException("Invalid email, password or MFA code");
            }
        }
        Instant now = Instant.now();
        String token = jwt.issue(user.getId(), user.getEmail(), profile.roles(), profile.permissions(),
                profile.employeeId(), now);

        Session session = new Session();
        session.setUserId(user.getId());
        session.setTokenHash(sha256(token));
        session.setExpiresAt(jwt.expiryFrom(now));
        sessions.save(session);

        audit.recordIndependent("LOGIN", "users", user.getId(), "SUCCESS", user.getId());
        return new LoginResult(token, "Bearer", jwt.expiryFrom(now), profile, false);
    }

    /** Revoke the session represented by a raw bearer token. Only its SHA-256 hash is stored. */
    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        sessions.deleteByTokenHash(sha256(rawToken.trim()));
    }

    /** Revoke every persisted session for the specified user. */
    @Transactional
    public void logoutAll(UUID userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId is required");
        }
        long revoked = sessions.deleteByUserId(userId);
        audit.recordIndependent("LOGOUT_ALL", "users", userId, "SUCCESS; revokedSessions=" + revoked, userId);
    }

    @Transactional(readOnly = true)
    public Profile me(UUID userId) {
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return profile(user);
    }

    private Profile profile(User user) {
        List<UserRole> assignments = userRoles.findByUserIdAndRevokedAtIsNull(user.getId());
        // Only GLOBAL assignments become global Spring Security role authorities.
        // Scoped assignments are deliberately not elevated to global roles.
        List<UUID> globalRoleIds = assignments.stream()
                .filter(a -> "GLOBAL".equalsIgnoreCase(a.getScopeType()))
                .map(UserRole::getRoleId).distinct().toList();
        Set<String> roleCodes = roles.findAllById(globalRoleIds).stream()
                .map(Role::getCode).collect(Collectors.toSet());

        // Only GLOBAL assignments are emitted as global permissions in the JWT.
        // Department/project scoped assignments must be enforced against the target resource
        // by a scope-aware service check; they must never become global authorities.
        Set<String> permissionCodes = Set.of();
        if (!globalRoleIds.isEmpty()) {
            List<UUID> permissionIds = rolePermissions.findByRoleIdIn(globalRoleIds).stream()
                    .map(RolePermission::getPermissionId).distinct().toList();
            permissionCodes = permissions.findAllById(permissionIds).stream()
                    .map(Permission::getCode).collect(Collectors.toSet());
        }
        Optional<Employee> emp = employees.findByUserId(user.getId());
        return new Profile(user.getId(), user.getEmail(), roleCodes, permissionCodes,
                emp.map(Employee::getId).orElse(null), emp.map(Employee::getEmployeeCode).orElse(null),
                emp.map(Employee::getDepartmentId).orElse(null));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
