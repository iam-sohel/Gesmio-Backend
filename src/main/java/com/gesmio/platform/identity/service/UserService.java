
package com.gesmio.platform.identity.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.identity.entity.User;
import com.gesmio.platform.identity.repository.UserRepository;

import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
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
public class UserService {

    private static final Set<String> RESERVED_PARAMS =
            Set.of("page", "size", "sort");

    private static final Set<String> ALLOWED_FILTERS =
            Set.of("status", "email");

    private static final Set<String> ALLOWED_STATUSES =
            Set.of("ACTIVE", "INACTIVE", "SUSPENDED", "LOCKED");

    private final UserRepository repository;
    private final AuditService auditService;

    public UserService(
            UserRepository repository,
            AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<User> list(
            Map<String, String> filters,
            Pageable pageable) {

        QueryRequestGuard.validate(User.class, filters, pageable);

        Map<String, String> safeFilters =
                filters == null ? Map.of() : filters;

        Specification<User> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {

                String field = entry.getKey();

                if (RESERVED_PARAMS.contains(field)) {
                    continue;
                }

                if (!ALLOWED_FILTERS.contains(field)) {
                    throw new BadRequestException(
                            "Filtering by '" + field + "' is not supported");
                }

                String raw = entry.getValue();

                if (raw == null || raw.isBlank()) {
                    throw new BadRequestException(
                            "Filter '" + field + "' cannot be empty");
                }

                String value = raw.trim();

                switch (field) {
                    case "email" ->
                            predicates.add(cb.equal(
                                    cb.lower(root.get("email")),
                                    normalizeEmail(value)));

                    case "status" ->
                            predicates.add(cb.equal(
                                    root.get("status"),
                                    normalizeStatus(value)));

                    default -> throw new BadRequestException(
                            "Unsupported filter: " + field);
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<User> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public User get(UUID id) {

        if (id == null) {
            throw new BadRequestException("User ID is required");
        }

        return repository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "User not found: " + id));
    }

    /*
     * Account creation must be handled by a dedicated registration
     * service that hashes the raw password server-side.
     *
     * This method intentionally does not accept passwordHash from
     * an API-bound entity.
     */
    public User create(User request) {

        if (request == null) {
            throw new BadRequestException("User is required");
        }

        String email = normalizeEmail(request.getEmail());

        if (repository.existsByEmailIgnoreCase(email)) {
            throw new BadRequestException("Email already exists");
        }

        User user = new User();
        user.setEmail(email);
        user.setStatus(normalizeStatus(request.getStatus()));

        // Password hash must be assigned by the authentication
        // registration workflow, not copied from the request.

        User saved = repository.save(user);

        auditService.record(
                "CREATE", "users", saved.getId(), "SUCCESS");

        return saved;
    }

    public User update(UUID id, User patch) {

        if (id == null) {
            throw new BadRequestException("User ID is required");
        }

        if (patch == null) {
            throw new BadRequestException("User update is required");
        }

        User existing = get(id);

        if (patch.getEmail() != null) {

            String email = normalizeEmail(patch.getEmail());

            if (!email.equalsIgnoreCase(existing.getEmail())
                    && repository.existsByEmailIgnoreCaseAndIdNot(email, id)) {
                throw new BadRequestException("Email already exists");
            }

            existing.setEmail(email);
        }

        if (patch.getStatus() != null) {
            existing.setStatus(normalizeStatus(patch.getStatus()));
        }

        // Password changes must go through a dedicated authentication
        // service that verifies the current password and hashes the new one.
        if (patch.getPasswordHash() != null) {
            throw new BadRequestException(
                    "Password cannot be changed through user update");
        }

        User saved = repository.save(existing);

        auditService.record(
                "UPDATE", "users", id, "SUCCESS");

        return saved;
    }

    public void delete(UUID id) {

        if (id == null) {
            throw new BadRequestException("User ID is required");
        }

        User existing = get(id);

        // Do not hard-delete identity accounts through generic CRUD.
        // Use the account deactivation workflow instead.
        throw new BadRequestException(
                "User deletion is not permitted. Deactivate the account instead.");
    }

    private static String normalizeEmail(String email) {

        if (email == null || email.isBlank()) {
            throw new BadRequestException("A valid email is required");
        }

        String normalized = email.trim().toLowerCase(Locale.ROOT);

        if (normalized.length() > 254
                || !normalized.matches(
                "^[A-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Z0-9](?:[A-Z0-9-]{0,61}[A-Z0-9])?(?:\\.[A-Z0-9](?:[A-Z0-9-]{0,61}[A-Z0-9])?)+$"
                        .toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("A valid email is required");
        }

        return normalized;
    }

    private static String normalizeStatus(String status) {

        String value = status == null || status.isBlank()
                ? "ACTIVE"
                : status.trim().toUpperCase(Locale.ROOT);

        if (!ALLOWED_STATUSES.contains(value)) {
            throw new BadRequestException("Unsupported user status");
        }

        return value;
    }
}
