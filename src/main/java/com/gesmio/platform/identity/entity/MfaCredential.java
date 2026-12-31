package com.gesmio.platform.identity.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "mfa_credentials", uniqueConstraints = @UniqueConstraint(
        name = "uk_mfa_credentials_user_id", columnNames = "user_id"))
@Getter
@Setter
@NoArgsConstructor
public class MfaCredential {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true)
    private UUID userId;

    @Column(name = "credential_type", nullable = false, length = 40)
    private String credentialType = "TOTP";

    @JsonIgnore
    @Column(name = "secret_encrypted", length = 512)
    private String secretEncrypted;

    @JsonIgnore
    @Column(name = "pending_secret_encrypted", length = 512)
    private String pendingSecretEncrypted;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = false;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "last_used_step", nullable = false)
    private long lastUsedStep = -1L;

    @JsonIgnore
    @Column(name = "recovery_code_hashes", columnDefinition = "text")
    private String recoveryCodeHashes;
}
