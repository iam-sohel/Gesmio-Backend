
package com.gesmio.platform.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.gesmio.platform.identity.repository.SessionRepository;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.time.Instant;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.ArrayList;
import java.util.Collection;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {

        http
                .csrf(AbstractHttpConfigurer::disable)
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true).maxAgeInSeconds(31536000))
                )
                .cors(Customizer.withDefaults())
                .sessionManagement(s ->
                        s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(a -> a

                        // Actuator endpoints
                        .requestMatchers(
                                "/actuator/health",
                                "/actuator/info"
                        ).permitAll()

                        // API documentation is restricted to administrators.
                        .requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs/**"
                        ).hasRole("ADMIN")

                        // Public authentication endpoint
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/auth/login"
                        ).permitAll()

                        // Authenticated self-service endpoints
                        .requestMatchers(
                                "/api/v1/me/**",
                                "/api/v1/auth/**"
                        ).authenticated()

                        // Administrative control-plane APIs must never fall through to
                        // the default authenticated-only rule.
                        .requestMatchers(
                                "/api/v1/identity/**",
                                "/api/v1/authorization/**",
                                "/api/v1/audit/**",
                                "/api/v1/administration/**"
                        ).hasRole("ADMIN")

                        // Dynamic permission-based API authorization (MODULE_ACTION codes).
                        .requestMatchers(HttpMethod.GET, "/api/v1/products/**").hasAuthority("PERM_PRODUCT_READ")
                        .requestMatchers("/api/v1/products/**").hasAuthority("PERM_PRODUCT_WRITE")
                        // Project/task scoped roles are checked against the database in their services.
                        .requestMatchers("/api/v1/projects/**", "/api/v1/tasks/**").authenticated()
                        // Leave: policies are org configuration needed to apply; every other GET is an
                        // organization-wide list and is HR/Admin only. Employees use /me/**, managers use /manager/**.
                        .requestMatchers(HttpMethod.GET, "/api/v1/leave/leave-policies", "/api/v1/leave/leave-policies/**").hasAuthority("PERM_LEAVE_READ")
                        .requestMatchers(HttpMethod.GET, "/api/v1/leave/**").hasAnyRole("ADMIN", "HR")
                        .requestMatchers("/api/v1/leave/**").hasAuthority("PERM_LEAVE_WRITE")
                        // Attendance: organization-wide GETs and HR/Admin adjustment decisions are HR/Admin only.
                        // Self-service is /me; manager decisions use the scoped /manager endpoint.
                        .requestMatchers(HttpMethod.GET, "/api/v1/attendance/**").hasAnyRole("ADMIN", "HR")
                        .requestMatchers(HttpMethod.POST, "/api/v1/attendance/attendance-adjustments/*/decision").hasAnyRole("ADMIN", "HR")
                        .requestMatchers("/api/v1/attendance/**").hasAuthority("PERM_ATTENDANCE_WRITE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/documents/**").hasAuthority("PERM_DOCUMENT_READ")
                        .requestMatchers("/api/v1/documents/**").hasAuthority("PERM_DOCUMENT_WRITE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/support/**").hasAuthority("PERM_SUPPORT_READ")
                        .requestMatchers("/api/v1/support/**").hasAuthority("PERM_SUPPORT_WRITE")
                        // Employee directory: listing is HR/Admin only. Single-record reads are
                        // authenticated and enforced per record by EmployeeScopeService (self, reporting tree, HR/Admin).
                        .requestMatchers(HttpMethod.GET, "/api/v1/employees/employees").hasAnyRole("ADMIN", "HR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/employees/employees/**").authenticated()
                        // Reporting relationships and employment records are organization-wide.
                        .requestMatchers(HttpMethod.GET, "/api/v1/employees/**").hasAnyRole("ADMIN", "HR")
                        .requestMatchers("/api/v1/employees/**").hasAuthority("PERM_EMPLOYEE_WRITE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/organization/**").hasAuthority("PERM_ORGANIZATION_READ")
                        .requestMatchers("/api/v1/organization/**").hasAuthority("PERM_ORGANIZATION_WRITE")
                        .requestMatchers("/api/v1/recruitment/**").hasAuthority("PERM_RECRUITMENT_ACCESS")
                        .requestMatchers(HttpMethod.GET, "/api/v1/announcements/**").authenticated()
                        .requestMatchers("/api/v1/announcements/**").hasAnyAuthority("PERM_ANNOUNCEMENT_WRITE", "ROLE_ADMIN", "ROLE_HR")

                        // Manager workspace: every read is scoped server-side to the caller's reporting tree.
                        .requestMatchers("/api/v1/manager/**").hasAnyAuthority("PERM_MANAGER_ACCESS", "ROLE_MANAGER", "ROLE_ADMIN", "ROLE_HR")

                        // All remaining endpoints require authentication
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(o ->
                        o.jwt(j ->
                                j.jwtAuthenticationConverter(jwtAuthenticationConverter())
                        )
                );

        return http.build();
    }

    /**
     * Converts roles from the JWT "roles" claim
     * into Spring Security ROLE_ authorities.
     */
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> authorities = new ArrayList<>();
            Object rolesClaim = jwt.getClaims().get("roles");
            if (rolesClaim instanceof Collection<?> roleValues) {
                for (Object role : roleValues) {
                    if (role != null && !role.toString().isBlank()) {
                        authorities.add(new SimpleGrantedAuthority(
                                "ROLE_" + role.toString().trim().toUpperCase(java.util.Locale.ROOT)));
                    }
                }
            }
            Object permissionsClaim = jwt.getClaims().get("permissions");
            if (permissionsClaim instanceof Collection<?> permissionValues) {
                for (Object permission : permissionValues) {
                    if (permission != null && !permission.toString().isBlank()) {
                        authorities.add(new SimpleGrantedAuthority(
                                "PERM_" + permission.toString().trim().toUpperCase(java.util.Locale.ROOT)));
                    }
                }
            }
            return authorities;
        });
        return converter;
    }

    /**
     * BCrypt password encoder.
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * JWT secret key using HS256.
     */
    @Bean
    SecretKey jwtSecretKey(
            @Value("${app.jwt.secret}") String secret
    ) {

        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);

        if (bytes.length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET must be at least 32 characters long"
            );
        }

        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    /**
     * JWT encoder.
     */
    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        return new NimbusJwtEncoder(
                new ImmutableSecret<>(jwtSecretKey)
        );
    }

    /**
     * JWT decoder using HS256.
     */
    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSecretKey,
                          SessionRepository sessions,
                          @Value("${app.jwt.issuer:gesmio}") String issuer,
                          @Value("${app.jwt.audience:gesmio-api}") String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        OAuth2TokenValidator<org.springframework.security.oauth2.jwt.Jwt> issuerAndTime =
                JwtValidators.createDefaultWithIssuer(issuer);
        OAuth2TokenValidator<org.springframework.security.oauth2.jwt.Jwt> audienceValidator = jwt ->
                jwt.getAudience() != null && jwt.getAudience().contains(audience)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(
                                new OAuth2Error("invalid_token", "Required JWT audience is missing", null));
        decoder.setJwtValidator(jwt -> {
            OAuth2TokenValidatorResult issuerResult = issuerAndTime.validate(jwt);
            if (issuerResult.hasErrors()) return issuerResult;
            return audienceValidator.validate(jwt);
        });

        return token -> {
            var jwt = decoder.decode(token);
            try {
                String tokenHash = HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256")
                                .digest(token.getBytes(StandardCharsets.UTF_8)));
                if (!sessions.existsByTokenHashAndExpiresAtAfter(tokenHash, Instant.now())) {
                    throw new JwtException("Session is no longer active");
                }
                return jwt;
            } catch (JwtException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new JwtException("Unable to validate session", ex);
            }
        };
    }

    /**
     * CORS configuration.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins}") String origins
    ) {

        CorsConfiguration cfg = new CorsConfiguration();

        cfg.setAllowedOrigins(
                Arrays.stream(origins.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toList()
        );

        cfg.setAllowedMethods(
                List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD")
        );

        cfg.setAllowedHeaders(
                List.of("Authorization", "Content-Type", "X-Request-Id")
        );

        cfg.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/api/**", cfg);

        return source;
    }
}
