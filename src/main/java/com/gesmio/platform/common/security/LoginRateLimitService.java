package com.gesmio.platform.common.security;

import com.gesmio.platform.common.exception.RateLimitExceededException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

/**
 * PostgreSQL-backed rate limiter shared by every application instance.
 * The database stores only SHA-256 bucket keys, never raw email addresses or IPs.
 */
@Service
public class LoginRateLimitService {

    private static final String UPSERT_SQL = """
            INSERT INTO login_rate_limits (bucket_key, window_started_at, attempt_count, blocked_until)
            VALUES (?, now(), 1, NULL)
            ON CONFLICT (bucket_key) DO UPDATE SET
                window_started_at = CASE
                    WHEN login_rate_limits.window_started_at <= now() - (? * interval '1 minute')
                    THEN now() ELSE login_rate_limits.window_started_at END,
                attempt_count = CASE
                    WHEN login_rate_limits.window_started_at <= now() - (? * interval '1 minute')
                    THEN 1 ELSE login_rate_limits.attempt_count + 1 END,
                blocked_until = CASE
                    WHEN login_rate_limits.window_started_at <= now() - (? * interval '1 minute')
                    THEN NULL
                    WHEN login_rate_limits.blocked_until > now()
                    THEN login_rate_limits.blocked_until
                    WHEN login_rate_limits.attempt_count + 1 >= ?
                    THEN now() + (? * interval '1 minute')
                    ELSE NULL END
            RETURNING COALESCE(blocked_until > now(), FALSE)
            """;

    private final JdbcTemplate jdbc;
    private final int windowMinutes;
    private final int maxAttempts;
    private final int blockMinutes;

    public LoginRateLimitService(
            JdbcTemplate jdbc,
            @Value("${app.security.login-rate-limit.window-minutes:15}") int windowMinutes,
            @Value("${app.security.login-rate-limit.max-attempts:10}") int maxAttempts,
            @Value("${app.security.login-rate-limit.block-minutes:15}") int blockMinutes) {
        if (windowMinutes < 1 || maxAttempts < 1 || blockMinutes < 1) {
            throw new IllegalArgumentException("Login rate-limit settings must be positive");
        }
        this.jdbc = jdbc;
        this.windowMinutes = windowMinutes;
        this.maxAttempts = maxAttempts;
        this.blockMinutes = blockMinutes;
    }

    public void assertAllowed(String email, String remoteAddress) {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        String normalizedIp = remoteAddress == null || remoteAddress.isBlank()
                ? "unknown" : remoteAddress.trim();

        // Do not use short-circuit evaluation here: both buckets must be incremented
        // on every attempt, even when the email bucket is already blocked.
        boolean emailBlocked = recordAttempt("email:" + normalizedEmail);
        boolean ipBlocked = recordAttempt("ip:" + normalizedIp);
        if (emailBlocked || ipBlocked) {
            throw new RateLimitExceededException(
                    "Too many login attempts. Try again later.");
        }
    }

    @Transactional
    public void clearAfterSuccessfulLogin(String email, String remoteAddress) {
        jdbc.update("DELETE FROM login_rate_limits WHERE bucket_key IN (?, ?)",
                hash("email:" + (email == null ? "" : email.trim().toLowerCase(Locale.ROOT))),
                hash("ip:" + (remoteAddress == null || remoteAddress.isBlank()
                        ? "unknown" : remoteAddress.trim())));
    }

    @Scheduled(fixedDelayString = "${app.security.login-rate-limit.cleanup-ms:3600000}")
    public void removeExpiredBuckets() {
        jdbc.update("DELETE FROM login_rate_limits WHERE window_started_at < now() - interval '1 day'"
                + " AND (blocked_until IS NULL OR blocked_until < now())");
    }

    private boolean recordAttempt(String rawKey) {
        Boolean blocked = jdbc.queryForObject(UPSERT_SQL, Boolean.class,
                hash(rawKey), windowMinutes, windowMinutes, windowMinutes,
                maxAttempts, blockMinutes);
        return Boolean.TRUE.equals(blocked);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
