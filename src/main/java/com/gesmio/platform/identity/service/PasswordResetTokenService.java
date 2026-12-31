package com.gesmio.platform.identity.service;


import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.identity.entity.PasswordResetToken;
import com.gesmio.platform.identity.repository.PasswordResetTokenRepository;
import com.gesmio.platform.identity.repository.UserRepository;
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

/** Entity-specific CRUD implementation for PasswordResetToken. */
@Service
@Transactional
public class PasswordResetTokenService {

    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> ALLOWED_FILTERS = Set.of("expiresAt", "userId");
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

    private final PasswordResetTokenRepository repository;
    private final AuditService auditService;
    private final UserRepository users;

    public PasswordResetTokenService(PasswordResetTokenRepository repository, AuditService auditService, UserRepository users) {
        this.repository = repository;
        this.auditService = auditService;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public PageResponse<PasswordResetToken> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(PasswordResetToken.class, filters, pageable);
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;
        Specification<PasswordResetToken> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) continue;
                if (!ALLOWED_FILTERS.contains(field)) throw new BadRequestException("Filtering by '" + field + "' is not supported");
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + field + "' cannot be empty");
                predicates.add(cb.equal(root.get(field), convert(root.get(field).getJavaType(), field, raw.trim())));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<PasswordResetToken> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public PasswordResetToken get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("password_reset_tokens not found: " + id));
    }

    public PasswordResetToken create(PasswordResetToken entity) {
        if (entity == null) throw new BadRequestException("PasswordResetToken is required");
        entity.setId(null);
        require(entity.getUserId(), "User ID is required");
        if (!users.existsById(entity.getUserId())) throw new ResourceNotFoundException("User not found: " + entity.getUserId());
        requireText(entity.getTokenHash(), "Token hash is required");
        require(entity.getExpiresAt(), "Expiry is required");
        if (!entity.getExpiresAt().isAfter(Instant.now())) throw new BadRequestException("Reset token expiry must be in the future");
        PasswordResetToken saved = repository.save(entity);
        auditService.record("CREATE", "password_reset_tokens", saved.getId(), "SUCCESS");
        return saved;
    }

    public PasswordResetToken update(UUID id, PasswordResetToken patch) {
        if (patch == null) throw new BadRequestException("PasswordResetToken update is required");
        PasswordResetToken existing = get(id);
        if (patch.getExpiresAt() != null) { if (!patch.getExpiresAt().isAfter(Instant.now())) throw new BadRequestException("Expiry must be in the future"); existing.setExpiresAt(patch.getExpiresAt()); }
        PasswordResetToken saved = repository.save(existing);
        auditService.record("UPDATE", "password_reset_tokens", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        PasswordResetToken existing = get(id);
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "password_reset_tokens", id, "SUCCESS");
    }


    private static void require(Object value, String message) { if (value == null) throw new BadRequestException(message); }
    private static String requireText(String value, String message) { if (value == null || value.isBlank()) throw new BadRequestException(message); return value.trim(); }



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
