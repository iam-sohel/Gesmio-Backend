package com.gesmio.platform.identity.auth;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.identity.entity.MfaCredential;
import com.gesmio.platform.identity.repository.MfaCredentialRepository;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MfaService {
    public record Enrollment(String secret, String otpauthUri) {}
    public record EnabledResult(List<String> recoveryCodes) {}

    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final MfaCredentialRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final byte[] encryptionKey;

    public MfaService(MfaCredentialRepository repository, PasswordEncoder passwordEncoder,
                      AuditService audit,
                      @Value("${app.mfa.encryption-key}") String key) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        try {
            this.encryptionKey = Base64.getDecoder().decode(key);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must be Base64 encoded", ex);
        }
        if (this.encryptionKey.length != 32) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must decode to exactly 32 bytes");
        }
    }

    @Transactional
    public Enrollment beginEnrollment(UUID userId, String email) {
        MfaCredential credential = repository.findByUserId(userId).orElseGet(() -> {
            MfaCredential c = new MfaCredential();
            c.setUserId(userId);
            c.setCredentialType("TOTP");
            return c;
        });
        if (credential.isEnabled()) throw new BadRequestException("MFA is already enabled");
        String secret = randomSecret();
        credential.setPendingSecretEncrypted(encrypt(secret));
        repository.save(credential);
        String label = "Gesmio:" + email;
        String uri = "otpauth://totp/" + urlEncode(label)
                + "?secret=" + secret + "&issuer=Gesmio&algorithm=SHA1&digits=6&period=30";
        audit.record("MFA_ENROLLMENT_STARTED", "mfa_credentials", credential.getId(), "SUCCESS");
        return new Enrollment(secret, uri);
    }

    @Transactional
    public EnabledResult confirmEnrollment(UUID userId, String code) {
        MfaCredential credential = repository.findByUserId(userId)
                .orElseThrow(() -> new BadRequestException("MFA enrollment has not been started"));
        if (credential.getPendingSecretEncrypted() == null) {
            throw new BadRequestException("MFA enrollment has not been started");
        }
        String secret = decrypt(credential.getPendingSecretEncrypted());
        Long enrollmentStep = matchingTotpStep(secret, code, Instant.now());
        if (enrollmentStep == null) {
            throw new BadRequestException("Invalid authenticator code");
        }
        List<String> recoveryCodes = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String recovery = randomRecoveryCode();
            recoveryCodes.add(recovery);
            hashes.add(passwordEncoder.encode(recovery));
        }
        credential.setSecretEncrypted(credential.getPendingSecretEncrypted());
        credential.setPendingSecretEncrypted(null);
        credential.setEnabled(true);
        credential.setVerifiedAt(Instant.now());
        credential.setLastUsedStep(enrollmentStep);
        credential.setRecoveryCodeHashes(String.join("\n", hashes));
        repository.save(credential);
        audit.record("MFA_ENABLED", "mfa_credentials", credential.getId(), "SUCCESS");
        return new EnabledResult(List.copyOf(recoveryCodes));
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(UUID userId) {
        return repository.findByUserId(userId).map(MfaCredential::isEnabled).orElse(false);
    }

    @Transactional
    public boolean verifyLoginCode(UUID userId, String code) {
        MfaCredential credential = repository.findByUserIdForUpdate(userId).orElse(null);
        if (credential == null || !credential.isEnabled()) return true;
        if (code == null || code.isBlank()) return false;
        String secret = decrypt(credential.getSecretEncrypted());
        Long matchedStep = matchingTotpStep(secret, code, Instant.now());
        if (matchedStep != null && matchedStep > credential.getLastUsedStep()) {
            credential.setLastUsedStep(matchedStep);
            repository.save(credential);
            return true;
        }

        String stored = credential.getRecoveryCodeHashes();
        if (stored == null || stored.isBlank()) return false;
        String[] hashes = stored.split("\n");
        for (int i = 0; i < hashes.length; i++) {
            if (passwordEncoder.matches(code.trim(), hashes[i])) {
                hashes[i] = "";
                credential.setRecoveryCodeHashes(String.join("\n", hashes).replaceAll("(?m)^\\s*$\\n?", ""));
                repository.save(credential);
                audit.record("MFA_RECOVERY_CODE_USED", "mfa_credentials", credential.getId(), "SUCCESS");
                return true;
            }
        }
        return false;
    }

    @Transactional
    public void disable(UUID userId, String code) {
        MfaCredential credential = repository.findByUserId(userId)
                .orElseThrow(() -> new BadRequestException("MFA is not configured"));
        if (!credential.isEnabled() || !verifyLoginCode(userId, code)) {
            throw new BadRequestException("Invalid MFA verification code");
        }
        credential.setEnabled(false);
        credential.setSecretEncrypted(null);
        credential.setPendingSecretEncrypted(null);
        credential.setRecoveryCodeHashes(null);
        credential.setVerifiedAt(null);
        repository.save(credential);
        audit.record("MFA_DISABLED", "mfa_credentials", credential.getId(), "SUCCESS");
    }

    private String encrypt(String plain) {
        try {
            byte[] iv = new byte[12]; RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            ByteBuffer out = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted);
            return Base64.getEncoder().encodeToString(out.array());
        } catch (Exception ex) { throw new IllegalStateException("Unable to encrypt MFA secret", ex); }
    }

    private String decrypt(String encoded) {
        try {
            byte[] data = Base64.getDecoder().decode(encoded);
            byte[] iv = java.util.Arrays.copyOfRange(data, 0, 12);
            byte[] ciphertext = java.util.Arrays.copyOfRange(data, 12, data.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception ex) { throw new IllegalStateException("Unable to decrypt MFA secret", ex); }
    }

    private static Long matchingTotpStep(String secret, String code, Instant now) {
        if (code == null || !code.matches("\\d{6}")) return null;
        long counter = now.getEpochSecond() / 30;
        try {
            byte[] key = decodeBase32(secret);
            for (long offset = -1; offset <= 1; offset++) {
                long step = counter + offset;
                byte[] msg = ByteBuffer.allocate(8).putLong(step).array();
                Mac mac = Mac.getInstance("HmacSHA1");
                mac.init(new SecretKeySpec(key, "HmacSHA1"));
                byte[] hash = mac.doFinal(msg);
                int index = hash[hash.length - 1] & 0x0f;
                int binary = ((hash[index] & 0x7f) << 24) | ((hash[index + 1] & 0xff) << 16)
                        | ((hash[index + 2] & 0xff) << 8) | (hash[index + 3] & 0xff);
                String expected = String.format(Locale.ROOT, "%06d", binary % 1_000_000);
                if (java.security.MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                        code.getBytes(StandardCharsets.US_ASCII))) return step;
            }
        } catch (Exception ex) { return null; }
        return null;
    }

    private static String randomSecret() {
        byte[] bytes = new byte[20]; RANDOM.nextBytes(bytes);
        return encodeBase32(bytes);
    }

    private static String randomRecoveryCode() {
        byte[] bytes = new byte[9]; RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).toUpperCase(Locale.ROOT);
    }

    private static String encodeBase32(byte[] data) {
        StringBuilder out = new StringBuilder(); int buffer = 0, bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xff); bits += 8;
            while (bits >= 5) { out.append(BASE32.charAt((buffer >> (bits - 5)) & 31)); bits -= 5; }
        }
        if (bits > 0) out.append(BASE32.charAt((buffer << (5 - bits)) & 31));
        return out.toString();
    }

    private static byte[] decodeBase32(String value) {
        String s = value.replace("=", "").toUpperCase(Locale.ROOT);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (char c : s.toCharArray()) {
            int n = BASE32.indexOf(c); if (n < 0) throw new IllegalArgumentException("Invalid Base32");
            buffer = (buffer << 5) | n; bits += 5;
            if (bits >= 8) { out.write((buffer >> (bits - 8)) & 0xff); bits -= 8; }
        }
        return out.toByteArray();
    }

    private static String urlEncode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
