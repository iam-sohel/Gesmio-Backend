package com.gesmio.platform.common.security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** JPA mapping for the PostgreSQL-backed distributed login rate-limit buckets. */
@Entity
@Table(
        name = "login_rate_limits",
        indexes = @Index(name = "ix_login_rate_limits_blocked_until", columnList = "blocked_until")
)
@Getter
@Setter
@NoArgsConstructor
public class LoginRateLimit {

    @Id
    @Column(name = "bucket_key", length = 64, nullable = false, updatable = false)
    private String bucketKey;

    @Column(name = "window_started_at", nullable = false)
    private Instant windowStartedAt;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount;

    @Column(name = "blocked_until")
    private Instant blockedUntil;
}
