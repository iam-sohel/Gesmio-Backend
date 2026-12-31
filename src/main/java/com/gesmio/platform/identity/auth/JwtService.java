package com.gesmio.platform.identity.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

@Component
public class JwtService {

    private final JwtEncoder encoder;
    private final long expiryMinutes;
    private final String issuer;
    private final String audience;

    public JwtService(JwtEncoder encoder,
                      @Value("${app.jwt.expiry-minutes:60}") long expiryMinutes,
                      @Value("${app.jwt.issuer:gesmio}") String issuer,
                      @Value("${app.jwt.audience:gesmio-api}") String audience) {
        if (expiryMinutes < 1 || expiryMinutes > 1440) {
            throw new IllegalStateException("JWT expiry must be between 1 and 1440 minutes");
        }
        if (issuer == null || issuer.isBlank() || audience == null || audience.isBlank()) {
            throw new IllegalStateException("JWT issuer and audience must be configured");
        }
        this.encoder = encoder;
        this.expiryMinutes = expiryMinutes;
        this.issuer = issuer.trim();
        this.audience = audience.trim();
    }

    public Instant expiryFrom(Instant issuedAt) {
        return issuedAt.plus(Duration.ofMinutes(expiryMinutes));
    }

    public String issue(UUID userId, String email, Collection<String> roles, Collection<String> permissions,
                        UUID employeeId, Instant issuedAt) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(java.util.List.of(audience))
                .issuedAt(issuedAt)
                .expiresAt(expiryFrom(issuedAt))
                .subject(userId.toString())
                .claim("email", email)
                .claim("roles", roles)
                .claim("permissions", permissions);
        if (employeeId != null) {
            claims.claim("employeeId", employeeId.toString());
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
