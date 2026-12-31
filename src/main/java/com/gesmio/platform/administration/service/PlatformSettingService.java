
package com.gesmio.platform.administration.service;

import com.gesmio.platform.administration.entity.PlatformSetting;
import com.gesmio.platform.administration.repository.PlatformSettingRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;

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

import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional
public class PlatformSettingService {

    private static final Set<String> RESERVED_PARAMS =
            Set.of("page", "size", "sort");

    private static final Set<String> FILTER_FIELDS =
            Set.of("settingKey", "category", "isActive", "version", "updatedBy");

    private final PlatformSettingRepository repository;
    private final AuditService auditService;
    private final JsonMapper objectMapper;

    public PlatformSettingService(
            PlatformSettingRepository repository,
            AuditService auditService,
            JsonMapper objectMapper) {

        this.repository = repository;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<PlatformSetting> list(
            Map<String, String> filters,
            Pageable pageable) {

        QueryRequestGuard.validate(PlatformSetting.class, filters, pageable);

        Map<String, String> safeFilters =
                filters == null ? Map.of() : filters;

        for (String key : safeFilters.keySet()) {
            if (!RESERVED_PARAMS.contains(key)
                    && !FILTER_FIELDS.contains(key)) {
                throw new BadRequestException(
                        "Filtering by '" + key + "' is not supported");
            }
        }

        Specification<PlatformSetting> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {
                String field = entry.getKey();

                if (RESERVED_PARAMS.contains(field)) {
                    continue;
                }

                String raw = entry.getValue();

                if (raw == null || raw.isBlank()) {
                    throw new BadRequestException(
                            "Filter '" + field + "' cannot be empty");
                }

                switch (field) {
                    case "settingKey" ->
                            predicates.add(cb.equal(
                                    cb.upper(root.get("settingKey")),
                                    raw.trim().toUpperCase(Locale.ROOT)));

                    case "category" ->
                            predicates.add(cb.equal(
                                    root.get("category"), raw.trim()));

                    case "isActive" -> {
                        if (!"true".equalsIgnoreCase(raw)
                                && !"false".equalsIgnoreCase(raw)) {
                            throw new BadRequestException(
                                    "Filter 'isActive' must be true or false");
                        }

                        predicates.add(cb.equal(
                                root.get("isActive"),
                                Boolean.valueOf(raw)));
                    }

                    case "version" -> {
                        try {
                            int version = Integer.parseInt(raw);

                            if (version < 1) {
                                throw new NumberFormatException();
                            }

                            predicates.add(cb.equal(
                                    root.get("version"), version));

                        } catch (NumberFormatException ex) {
                            throw new BadRequestException(
                                    "Filter 'version' must be a positive integer");
                        }
                    }

                    case "updatedBy" -> {
                        try {
                            predicates.add(cb.equal(
                                    root.get("updatedBy"),
                                    UUID.fromString(raw)));

                        } catch (IllegalArgumentException ex) {
                            throw new BadRequestException(
                                    "Filter 'updatedBy' must be a valid UUID");
                        }
                    }

                    default -> throw new BadRequestException(
                            "Unsupported filter: " + field);
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<PlatformSetting> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public PlatformSetting get(UUID id) {

        if (id == null) {
            throw new BadRequestException(
                    "Platform setting ID is required");
        }

        return repository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Platform setting not found: " + id));
    }

    public PlatformSetting create(PlatformSetting request) {

        if (request == null) {
            throw new BadRequestException(
                    "Platform setting request is required");
        }

        String key = normalizeKey(request.getSettingKey());

        validateKey(key);
        validateSettingValue(request.getSettingValue());

        if (repository.existsBySettingKeyIgnoreCase(key)) {
            throw new BadRequestException(
                    "Platform setting key already exists: " + key);
        }

        PlatformSetting setting = new PlatformSetting();

        setting.setSettingKey(key);
        setting.setCategory(normalizeOptional(request.getCategory()));
        setting.setSettingValue(request.getSettingValue());
        setting.setDescription(normalizeOptional(request.getDescription()));

        setting.setIsActive(
                request.getIsActive() == null
                        ? Boolean.TRUE
                        : request.getIsActive());

        setting.setVersion(
                request.getVersion() == null
                        ? 1
                        : request.getVersion());

        validateVersion(setting.getVersion());

        setting.setUpdatedBy(null);

        PlatformSetting saved = repository.save(setting);

        auditService.record(
                "CREATE", "platform_settings", saved.getId(), "SUCCESS");

        return saved;
    }

    public PlatformSetting update(UUID id, PlatformSetting request) {

        if (id == null) {
            throw new BadRequestException(
                    "Platform setting ID is required");
        }

        if (request == null) {
            throw new BadRequestException(
                    "Platform setting update request is required");
        }

        PlatformSetting existing = get(id);

        if (request.getSettingKey() != null) {

            String key = normalizeKey(request.getSettingKey());

            validateKey(key);

            if (!key.equalsIgnoreCase(existing.getSettingKey())
                    && repository.existsBySettingKeyIgnoreCaseAndIdNot(key, id)) {
                throw new BadRequestException(
                        "Platform setting key already exists: " + key);
            }

            existing.setSettingKey(key);
        }

        if (request.getCategory() != null) {
            existing.setCategory(
                    normalizeOptional(request.getCategory()));
        }

        if (request.getSettingValue() != null) {
            validateSettingValue(request.getSettingValue());
            existing.setSettingValue(request.getSettingValue());
        }

        if (request.getDescription() != null) {
            existing.setDescription(
                    normalizeOptional(request.getDescription()));
        }

        if (request.getIsActive() != null) {
            existing.setIsActive(request.getIsActive());
        }

        if (request.getVersion() != null) {
            validateVersion(request.getVersion());
            existing.setVersion(request.getVersion());
        }

        existing.setUpdatedBy(SecurityUtils.currentUserIdOrNull());

        PlatformSetting saved = repository.save(existing);

        auditService.record(
                "UPDATE", "platform_settings", id, "SUCCESS");

        return saved;
    }

    public void delete(UUID id) {

        PlatformSetting existing = get(id);

        repository.delete(existing);
        repository.flush();

        auditService.record(
                "DELETE", "platform_settings", id, "SUCCESS");
    }

    private String normalizeKey(String key) {

        if (key == null || key.isBlank()) {
            throw new BadRequestException("Setting key is required");
        }

        return key.trim().toUpperCase(Locale.ROOT);
    }

    private void validateKey(String key) {

        if (key.length() > 255) {
            throw new BadRequestException(
                    "Setting key must not exceed 255 characters");
        }

        if (!key.matches("^[A-Z0-9_.-]+$")) {
            throw new BadRequestException(
                    "Setting key contains invalid characters");
        }
    }

    private void validateSettingValue(String value) {

        if (value == null) {
            return;
        }

        try {
            objectMapper.readTree(value);

        } catch (Exception ex) {
            throw new BadRequestException(
                    "Setting value must contain valid JSON");
        }
    }

    private void validateVersion(Integer version) {

        if (version == null || version < 1) {
            throw new BadRequestException(
                    "Version must be greater than zero");
        }
    }

    private String normalizeOptional(String value) {

        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        return normalized.isEmpty() ? null : normalized;
    }
}
