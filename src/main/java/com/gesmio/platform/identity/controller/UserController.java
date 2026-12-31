
package com.gesmio.platform.identity.controller;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.ConflictException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.identity.entity.User;
import com.gesmio.platform.identity.repository.UserRepository;
import com.gesmio.platform.identity.repository.SessionRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin user management.
 * Passwords are hashed here and never returned.
 */
@RestController
@RequestMapping("/api/v1/identity/users")
@Transactional
public class UserController {

    public record UserResponse(
            UUID id,
            String email,
            String status,
            Instant createdAt
    ) {
        static UserResponse from(User user) {
            return new UserResponse(
                    user.getId(),
                    user.getEmail(),
                    user.getStatus(),
                    user.getCreatedAt()
            );
        }
    }

    public record CreateUserRequest(

            @NotBlank(message = "Email is required")
            @Email(message = "Invalid email format")
            @Size(max = 254, message = "Email must not exceed 254 characters")
            String email,

            @NotBlank(message = "Password is required")
            @Size(min = 8, max = 100,
                    message = "Password must be between 8 and 100 characters")
            String password,

            @Pattern(
                    regexp = "(?i)^(ACTIVE|INACTIVE)$",
                    message = "Status must be ACTIVE or INACTIVE"
            )
            String status
    ) {
    }

    public record UpdateUserRequest(

            @Email(message = "Invalid email format")
            @Size(max = 254, message = "Email must not exceed 254 characters")
            String email,

            @Pattern(
                    regexp = "(?i)^(ACTIVE|INACTIVE)$",
                    message = "Status must be ACTIVE or INACTIVE"
            )
            String status
    ) {
    }

    public record ResetPasswordRequest(

            @NotBlank(message = "New password is required")
            @Size(min = 8, max = 100,
                    message = "Password must be between 8 and 100 characters")
            String newPassword
    ) {
    }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final SessionRepository sessions;

    public UserController(
            UserRepository users,
            PasswordEncoder encoder,
            AuditService audit,
            SessionRepository sessions
    ) {
        this.users = users;
        this.encoder = encoder;
        this.audit = audit;
        this.sessions = sessions;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public PageResponse<UserResponse> list(
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return PageResponse.of(
                users.findAll(pageable).map(UserResponse::from)
        );
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public UserResponse get(@PathVariable UUID id) {
        return UserResponse.from(find(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(
            @Valid @RequestBody CreateUserRequest request
    ) {
        String email = request.email().trim();

        if (users.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email already registered");
        }

        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(request.password()));

        if (request.status() != null) {
            user.setStatus(request.status().toUpperCase());
        }

        User saved = users.save(user);

        audit.record("CREATE", "users", saved.getId(), "SUCCESS");

        return UserResponse.from(saved);
    }

    @PutMapping("/{id}")
    public UserResponse update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateUserRequest request
    ) {
        User user = find(id);
        boolean identityChanged = false;

        if (request.email() != null) {
            String email = request.email().trim();

            if (!email.equalsIgnoreCase(user.getEmail())) {
                if (users.existsByEmailIgnoreCase(email)) {
                    throw new ConflictException("Email already registered");
                }

                user.setEmail(email);
                identityChanged = true;
            }
        }

        if (request.status() != null
                && !request.status().equalsIgnoreCase(user.getStatus())) {

            user.setStatus(request.status().toUpperCase());
            identityChanged = true;
        }

        if (identityChanged) {
            sessions.deleteByUserId(id);
        }

        audit.record("UPDATE", "users", id, "SUCCESS");

        return UserResponse.from(user);
    }

    @PostMapping("/{id}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(
            @PathVariable UUID id,
            @Valid @RequestBody ResetPasswordRequest request
    ) {
        User user = find(id);

        user.setPasswordHash(encoder.encode(request.newPassword()));

        sessions.deleteByUserId(id);

        audit.record("RESET_PASSWORD", "users", id, "SUCCESS");
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {

        User user = find(id);

        // Deactivate instead of physically deleting referenced user records.
        user.setStatus("INACTIVE");

        sessions.deleteByUserId(id);

        audit.record("DEACTIVATE", "users", id, "SUCCESS");
    }

    private User find(UUID id) {
        return users.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found: " + id)
                );
    }
}
