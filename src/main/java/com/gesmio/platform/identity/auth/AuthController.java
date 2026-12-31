
package com.gesmio.platform.identity.auth;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.common.security.LoginRateLimitService;
import com.gesmio.platform.identity.entity.User;
import com.gesmio.platform.identity.repository.UserRepository;
import com.gesmio.platform.identity.repository.SessionRepository;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(max = 100) String password,
            @Size(max = 20) String mfaCode
    ) {}

    public record MfaCodeRequest(@NotBlank @Size(max = 32) String code) {}
    public record MfaEnrollmentRequest(@NotBlank @Size(max = 100) String currentPassword) {}

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = 8, max = 100) String newPassword
    ) {}

    private final AuthService authService;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final SessionRepository sessions;
    private final LoginRateLimitService loginRateLimit;
    private final MfaService mfaService;

    public AuthController(
            AuthService authService,
            UserRepository users,
            PasswordEncoder encoder,
            AuditService audit,
            SessionRepository sessions,
            LoginRateLimitService loginRateLimit,
            MfaService mfaService
    ) {
        this.authService = authService;
        this.users = users;
        this.encoder = encoder;
        this.audit = audit;
        this.sessions = sessions;
        this.loginRateLimit = loginRateLimit;
        this.mfaService = mfaService;
    }

    /**
     * Authenticate user and generate JWT.
     */
    @PostMapping("/login")
    public AuthService.LoginResult login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest
    ) {
        String remoteAddress = httpRequest.getRemoteAddr();
        loginRateLimit.assertAllowed(request.email(), remoteAddress);
        AuthService.LoginResult result =
                authService.login(request.email(), request.password(), request.mfaCode());
        // Clear both email and IP buckets only after the full login succeeds.
        // A password-only MFA challenge is not a completed authentication.
        if (!result.mfaRequired()) {
            loginRateLimit.clearAfterSuccessfulLogin(request.email(), remoteAddress);
        }
        return result;
    }

    /**
     * Start TOTP enrollment. The returned secret/URI must be shown only once to the user.
     */
    @PostMapping("/mfa/enroll")
    public MfaService.Enrollment beginMfaEnrollment(@Valid @RequestBody MfaEnrollmentRequest request) {
        User user = users.findById(SecurityUtils.currentUserId())
                .orElseThrow(() -> new com.gesmio.platform.common.exception.ResourceNotFoundException("User not found"));
        if (!encoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }
        return mfaService.beginEnrollment(user.getId(), user.getEmail());
    }

    /**
     * Verify first TOTP code and enable MFA. Recovery codes are returned once.
     */
    @PostMapping("/mfa/confirm")
    public MfaService.EnabledResult confirmMfaEnrollment(@Valid @RequestBody MfaCodeRequest request,
                                                           HttpServletRequest httpRequest) {
        loginRateLimit.assertAllowed("mfa:" + SecurityUtils.currentUserId(), httpRequest.getRemoteAddr());
        return mfaService.confirmEnrollment(SecurityUtils.currentUserId(), request.code());
    }

    /**
     * Disable MFA only after proving possession of an authenticator/recovery code.
     */
    @PostMapping("/mfa/disable")
    public void disableMfa(@Valid @RequestBody MfaCodeRequest request, HttpServletRequest httpRequest) {
        loginRateLimit.assertAllowed("mfa:" + SecurityUtils.currentUserId(), httpRequest.getRemoteAddr());
        mfaService.disable(SecurityUtils.currentUserId(), request.code());
        authService.logoutAll(SecurityUtils.currentUserId());
    }

    /**
     * Get currently authenticated user's profile.
     */
    @GetMapping("/me")
    public AuthService.Profile me() {
        return authService.me(
                SecurityUtils.currentUserId()
        );
    }

    /**
     * Revoke only the current bearer-token session.
     */
    @PostMapping("/logout")
    public void logout(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            authService.logout(header.substring(7).trim());
        }
    }

    /**
     * Revoke every active session belonging to the current user.
     */
    @PostMapping("/logout-all")
    public void logoutAll() {
        authService.logoutAll(SecurityUtils.currentUserId());
    }

    /**
     * Change password of currently authenticated user.
     */
    @PostMapping("/change-password")
    @Transactional
    public void changePassword(
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        User user = users.findById(
                SecurityUtils.currentUserId()
        ).orElseThrow(() -> new com.gesmio.platform.common.exception.ResourceNotFoundException(
                "Authenticated user not found"));

        if (!encoder.matches(
                request.currentPassword(),
                user.getPasswordHash()
        )) {
            throw new BadRequestException(
                    "Current password is incorrect"
            );
        }

        if (encoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("New password must be different from the current password");
        }
        if (!isStrongPassword(request.newPassword())) {
            throw new BadRequestException(
                    "Password must contain uppercase, lowercase, number and special character");
        }
        user.setPasswordHash(encoder.encode(request.newPassword()));
        // Revoke all previously issued bearer tokens after credential change.
        sessions.deleteByUserId(user.getId());

        audit.record(
                "CHANGE_PASSWORD",
                "users",
                user.getId(),
                "SUCCESS"
        );
    }

    private static boolean isStrongPassword(String password) {
        return password != null
                && password.length() >= 12
                && password.length() <= 100
                && password.chars().anyMatch(Character::isUpperCase)
                && password.chars().anyMatch(Character::isLowerCase)
                && password.chars().anyMatch(Character::isDigit)
                && password.chars().anyMatch(ch -> !Character.isLetterOrDigit(ch));
    }

    /**
     * Handle invalid login credentials.
     */
    @ExceptionHandler(BadCredentialsException.class)
    public ProblemDetail badCredentials(
            BadCredentialsException ex
    ) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                ex.getMessage()
        );
    }
}
