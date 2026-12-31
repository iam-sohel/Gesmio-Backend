package com.gesmio.platform.announcements.service;

import com.gesmio.platform.announcements.entity.Announcement;
import com.gesmio.platform.announcements.repository.AnnouncementRepository;
import com.gesmio.platform.announcements.repository.AnnouncementTargetRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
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
public class AnnouncementService {
    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> FILTER_FIELDS = Set.of(
            "createdBy", "title", "audienceType", "status", "publishAt", "expiresAt", "createdAt");
    private static final Set<String> ALLOWED_AUDIENCES = Set.of("ALL", "DEPARTMENT");
    private static final Set<String> ALLOWED_STATUSES = Set.of("DRAFT", "PUBLISHED", "ARCHIVED");

    private final AnnouncementRepository repository;
    private final AnnouncementTargetRepository targetRepository;
    private final AuditService auditService;

    public AnnouncementService(AnnouncementRepository repository,
            AnnouncementTargetRepository targetRepository, AuditService auditService) {
        this.repository = repository;
        this.targetRepository = targetRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<Announcement> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(Announcement.class, filters, pageable);
        Map<String, String> safe = filters == null ? Map.of() : filters;
        for (String key : safe.keySet()) {
            if (!RESERVED_PARAMS.contains(key) && !FILTER_FIELDS.contains(key)) {
                throw new BadRequestException("Filtering by '" + key + "' is not supported");
            }
        }
        boolean privileged = SecurityUtils.isPrivileged() || SecurityUtils.hasAuthority("PERM_ANNOUNCEMENT_WRITE");
        Specification<Announcement> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!privileged) {
                Instant now = Instant.now();
                predicates.add(cb.equal(root.get("status"), "PUBLISHED"));
                predicates.add(cb.equal(root.get("audienceType"), "ALL"));
                predicates.add(cb.or(cb.isNull(root.get("publishAt")), cb.lessThanOrEqualTo(root.get("publishAt"), now)));
                predicates.add(cb.or(cb.isNull(root.get("expiresAt")), cb.greaterThan(root.get("expiresAt"), now)));
            }
            for (Map.Entry<String, String> entry : safe.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) continue;
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + field + "' cannot be empty");
                switch (field) {
                    case "createdBy" -> predicates.add(cb.equal(root.get("createdBy"), parseUuid(raw, field)));
                    case "title" -> predicates.add(cb.like(cb.lower(root.get("title")), "%" + raw.trim().toLowerCase(Locale.ROOT) + "%"));
                    case "audienceType" -> predicates.add(cb.equal(root.get("audienceType"), normalizeUpper(raw)));
                    case "status" -> predicates.add(cb.equal(root.get("status"), normalizeUpper(raw)));
                    case "publishAt" -> predicates.add(cb.equal(root.get("publishAt"), parseInstant(raw, field)));
                    case "expiresAt" -> predicates.add(cb.equal(root.get("expiresAt"), parseInstant(raw, field)));
                    case "createdAt" -> predicates.add(cb.equal(root.get("createdAt"), parseInstant(raw, field)));
                    default -> throw new BadRequestException("Unsupported filter: " + field);
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<Announcement> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public Announcement get(UUID id) {
        if (id == null) throw new BadRequestException("Announcement ID is required");
        Announcement announcement = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found: " + id));
        if (!SecurityUtils.isPrivileged() && !SecurityUtils.hasAuthority("PERM_ANNOUNCEMENT_WRITE")) {
            Instant now = Instant.now();
            boolean visible = "PUBLISHED".equals(announcement.getStatus())
                    && "ALL".equals(announcement.getAudienceType())
                    && (announcement.getPublishAt() == null || !announcement.getPublishAt().isAfter(now))
                    && (announcement.getExpiresAt() == null || announcement.getExpiresAt().isAfter(now));
            if (!visible) throw new ResourceNotFoundException("Announcement not found: " + id);
        }
        return announcement;
    }

    public Announcement create(Announcement request) {
        if (request == null) throw new BadRequestException("Announcement request is required");
        String title = normalize(request.getTitle());
        String content = normalize(request.getContent());
        String audience = normalizeUpper(request.getAudienceType());
        String status = normalizeUpper(request.getStatus());
        validateText(title, content);
        validateAudience(audience);
        validateStatus(status);
        validateDates(request.getPublishAt(), request.getExpiresAt());
        Announcement entity = new Announcement();
        entity.setTitle(title);
        entity.setContent(content);
        entity.setAudienceType(audience);
        entity.setStatus(status);
        entity.setPublishAt(request.getPublishAt());
        entity.setExpiresAt(request.getExpiresAt());
        entity.setCreatedBy(SecurityUtils.currentUserIdOrNull());
        Announcement saved = repository.save(entity);
        auditService.record("CREATE", "announcements", saved.getId(), "SUCCESS");
        return saved;
    }

    public Announcement update(UUID id, Announcement patch) {
        if (patch == null) throw new BadRequestException("Announcement update request is required");
        Announcement existing = get(id);
        enforceManageAccess(existing);
        String title = patch.getTitle() == null ? existing.getTitle() : normalize(patch.getTitle());
        String content = patch.getContent() == null ? existing.getContent() : normalize(patch.getContent());
        String audience = patch.getAudienceType() == null ? existing.getAudienceType() : normalizeUpper(patch.getAudienceType());
        String status = patch.getStatus() == null ? existing.getStatus() : normalizeUpper(patch.getStatus());
        Instant publishAt = patch.getPublishAt() == null ? existing.getPublishAt() : patch.getPublishAt();
        Instant expiresAt = patch.getExpiresAt() == null ? existing.getExpiresAt() : patch.getExpiresAt();
        validateText(title, content);
        validateAudience(audience);
        validateStatus(status);
        validateStatusTransition(existing.getStatus(), status);
        validateDates(publishAt, expiresAt);
        existing.setTitle(title);
        existing.setContent(content);
        existing.setAudienceType(audience);
        existing.setStatus(status);
        existing.setPublishAt(publishAt);
        existing.setExpiresAt(expiresAt);
        Announcement saved = repository.save(existing);
        auditService.record("UPDATE", "announcements", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        Announcement existing = get(id);
        enforceManageAccess(existing);
        if (targetRepository.existsByAnnouncementId(id)) {
            throw new BadRequestException("Announcement cannot be deleted while department targets exist; delete its targets first");
        }
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "announcements", id, "SUCCESS");
    }

    private void enforceManageAccess(Announcement announcement) {
        if (SecurityUtils.isPrivileged()) return;
        UUID currentUserId = SecurityUtils.currentUserId();
        if (announcement.getCreatedBy() == null || !announcement.getCreatedBy().equals(currentUserId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Only the announcement creator or an administrator can modify this announcement");
        }
    }

    private void validateText(String title, String content) {
        if (title == null || title.isBlank()) throw new BadRequestException("Announcement title is required");
        if (title.length() > 255) throw new BadRequestException("Title must not exceed 255 characters");
        if (content == null || content.isBlank()) throw new BadRequestException("Announcement content is required");
    }
    private void validateAudience(String value) {
        if (!ALLOWED_AUDIENCES.contains(value)) throw new BadRequestException("Invalid audience type. Allowed values: " + ALLOWED_AUDIENCES);
    }
    private void validateStatus(String value) {
        if (!ALLOWED_STATUSES.contains(value)) throw new BadRequestException("Invalid announcement status. Allowed values: " + ALLOWED_STATUSES);
    }
    private void validateStatusTransition(String current, String next) {
        if (current.equals(next)) return;
        boolean allowed = ("DRAFT".equals(current) && ("PUBLISHED".equals(next) || "ARCHIVED".equals(next)))
                || ("PUBLISHED".equals(current) && "ARCHIVED".equals(next));
        if (!allowed) throw new BadRequestException("Invalid announcement status transition: " + current + " -> " + next);
    }
    private void validateDates(Instant publishAt, Instant expiresAt) {
        if (publishAt != null && expiresAt != null && !expiresAt.isAfter(publishAt))
            throw new BadRequestException("Expiry date must be after publish date");
    }
    private String normalize(String value) {
        if (value == null || value.isBlank()) throw new BadRequestException("Required announcement field cannot be empty");
        return value.trim();
    }
    private String normalizeUpper(String value) {
        if (value == null || value.isBlank()) throw new BadRequestException("Required announcement field cannot be empty");
        return value.trim().toUpperCase(Locale.ROOT);
    }
    private UUID parseUuid(String raw, String field) {
        try { return UUID.fromString(raw.trim()); }
        catch (IllegalArgumentException ex) { throw new BadRequestException("Filter '" + field + "' must be a valid UUID"); }
    }
    private Instant parseInstant(String raw, String field) {
        try { return Instant.parse(raw.trim()); }
        catch (RuntimeException ex) { throw new BadRequestException("Filter '" + field + "' must be a valid ISO-8601 instant"); }
    }
}
