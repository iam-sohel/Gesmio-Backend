
package com.gesmio.platform.announcements.service;

import com.gesmio.platform.announcements.entity.Announcement;
import com.gesmio.platform.announcements.entity.AnnouncementEmployeeTarget;
import com.gesmio.platform.announcements.entity.AnnouncementTarget;
import com.gesmio.platform.announcements.repository.AnnouncementEmployeeTargetRepository;
import com.gesmio.platform.announcements.repository.AnnouncementRepository;
import com.gesmio.platform.announcements.repository.AnnouncementTargetRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.service.CurrentEmployeeService;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Announcement reads and writes.
 *
 * Visibility is enforced in the backend.
 *
 * ADMIN/HR can see and manage all announcements.
 * Employees can see only published announcements matching their audience.
 * Creators can manage their own announcements, including private drafts.
 */
@Service
@Transactional
public class AnnouncementService {

    private static final Set<String> RESERVED_PARAMS =
            Set.of("page", "size", "sort");

    private static final Set<String> FILTER_FIELDS =
            Set.of("createdBy", "title", "audienceType", "status",
                    "publishAt", "expiresAt", "createdAt");

    private static final Set<String> ALLOWED_AUDIENCES =
            Set.of("ALL", "DEPARTMENT", "EMPLOYEE");

    private static final Set<String> ALLOWED_STATUSES =
            Set.of("DRAFT", "PUBLISHED", "ARCHIVED");

    private final AnnouncementRepository repository;
    private final AnnouncementTargetRepository targetRepository;
    private final AnnouncementEmployeeTargetRepository employeeTargetRepository;
    private final CurrentEmployeeService currentEmployee;
    private final AuditService auditService;

    public AnnouncementService(
            AnnouncementRepository repository,
            AnnouncementTargetRepository targetRepository,
            AnnouncementEmployeeTargetRepository employeeTargetRepository,
            CurrentEmployeeService currentEmployee,
            AuditService auditService) {

        this.repository = repository;
        this.targetRepository = targetRepository;
        this.employeeTargetRepository = employeeTargetRepository;
        this.currentEmployee = currentEmployee;
        this.auditService = auditService;
    }

    // -------------------------------------------------------------------------
    // LIST ANNOUNCEMENTS
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PageResponse<Announcement> list(
            Map<String, String> filters,
            Pageable pageable) {

        QueryRequestGuard.validate(Announcement.class, filters, pageable);

        Map<String, String> safe =
                filters == null ? Map.of() : filters;

        for (String key : safe.keySet()) {
            if (!RESERVED_PARAMS.contains(key)
                    && !FILTER_FIELDS.contains(key)) {
                throw new BadRequestException(
                        "Filtering by '" + key + "' is not supported");
            }
        }

        boolean privileged = SecurityUtils.isPrivileged();

        final Optional<Employee> profile =
                privileged ? Optional.empty() : currentEmployee.findOptional();

        final UUID departmentId =
                profile.map(Employee::getDepartmentId).orElse(null);

        final UUID employeeId =
                profile.map(Employee::getId).orElse(null);

        final Instant now = Instant.now();

        Specification<Announcement> spec = (root, query, cb) -> {

            List<Predicate> predicates = new ArrayList<>();

            if (!privileged) {
                predicates.add(
                        visibleTo(root, query, cb,
                                departmentId, employeeId, now));
            }

            for (Map.Entry<String, String> entry : safe.entrySet()) {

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

                    case "createdBy" ->
                            predicates.add(
                                    cb.equal(root.get("createdBy"),
                                            parseUuid(raw, field)));

                    case "title" ->
                            predicates.add(
                                    cb.like(
                                            cb.lower(root.get("title")),
                                            "%" + raw.trim().toLowerCase(Locale.ROOT) + "%"
                                    ));

                    case "audienceType" ->
                            predicates.add(
                                    cb.equal(root.get("audienceType"),
                                            normalizeUpper(raw)));

                    case "status" ->
                            predicates.add(
                                    cb.equal(root.get("status"),
                                            normalizeUpper(raw)));

                    case "publishAt" ->
                            predicates.add(
                                    cb.equal(root.get("publishAt"),
                                            parseInstant(raw, field)));

                    case "expiresAt" ->
                            predicates.add(
                                    cb.equal(root.get("expiresAt"),
                                            parseInstant(raw, field)));

                    case "createdAt" ->
                            predicates.add(
                                    cb.equal(root.get("createdAt"),
                                            parseInstant(raw, field)));

                    default ->
                            throw new BadRequestException(
                                    "Unsupported filter: " + field);
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Announcement> page =
                repository.findAll(spec, pageable);

        return PageResponse.of(page);
    }

    // -------------------------------------------------------------------------
    // GET ANNOUNCEMENT
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Announcement get(UUID id) {

        if (id == null) {
            throw new BadRequestException(
                    "Announcement ID is required");
        }

        Announcement announcement =
                repository.findById(id)
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "Announcement not found: " + id));

        if (!SecurityUtils.isPrivileged()
                && !isVisibleToCurrentUser(announcement)) {

            throw new ResourceNotFoundException(
                    "Announcement not found: " + id);
        }

        return announcement;
    }

    // -------------------------------------------------------------------------
    // LOAD MANAGEABLE ANNOUNCEMENT
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Announcement loadManageable(UUID id) {

        if (id == null) {
            throw new BadRequestException(
                    "Announcement ID is required");
        }

        Announcement announcement =
                repository.findById(id)
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "Announcement not found: " + id));

        enforceManageAccess(announcement);

        return announcement;
    }

    // -------------------------------------------------------------------------
    // CREATE ANNOUNCEMENT
    // -------------------------------------------------------------------------

    public Announcement create(Announcement request) {

        requireAnnouncementWritePermission();

        if (request == null) {
            throw new BadRequestException(
                    "Announcement request is required");
        }

        String title = normalize(request.getTitle());
        String content = normalize(request.getContent());
        String audience = normalizeUpper(request.getAudienceType());
        String status = normalizeUpper(request.getStatus());

        validateText(title, content);
        validateAudience(audience);
        validateStatus(status);

        validateDates(
                request.getPublishAt(),
                request.getExpiresAt());

        Announcement entity = new Announcement();

        entity.setTitle(title);
        entity.setContent(content);
        entity.setAudienceType(audience);
        entity.setStatus(status);
        entity.setPublishAt(request.getPublishAt());
        entity.setExpiresAt(request.getExpiresAt());
        entity.setCreatedBy(SecurityUtils.currentUserIdOrNull());

        Announcement saved = repository.save(entity);

        auditService.record(
                "CREATE",
                "announcements",
                saved.getId(),
                "SUCCESS");

        return saved;
    }

    // -------------------------------------------------------------------------
    // UPDATE ANNOUNCEMENT
    // -------------------------------------------------------------------------

    public Announcement update(UUID id, Announcement patch) {

        if (patch == null) {
            throw new BadRequestException(
                    "Announcement update request is required");
        }

        // Creator can update their own draft without employee read visibility.
        Announcement existing = loadManageable(id);

        String title =
                patch.getTitle() == null
                        ? existing.getTitle()
                        : normalize(patch.getTitle());

        String content =
                patch.getContent() == null
                        ? existing.getContent()
                        : normalize(patch.getContent());

        String audience =
                patch.getAudienceType() == null
                        ? existing.getAudienceType()
                        : normalizeUpper(patch.getAudienceType());

        String status =
                patch.getStatus() == null
                        ? existing.getStatus()
                        : normalizeUpper(patch.getStatus());

        Instant publishAt =
                patch.getPublishAt() == null
                        ? existing.getPublishAt()
                        : patch.getPublishAt();

        Instant expiresAt =
                patch.getExpiresAt() == null
                        ? existing.getExpiresAt()
                        : patch.getExpiresAt();

        validateText(title, content);
        validateAudience(audience);
        validateStatus(status);

        validateStatusTransition(
                existing.getStatus(),
                status);

        validateDates(publishAt, expiresAt);

        existing.setTitle(title);
        existing.setContent(content);
        existing.setAudienceType(audience);
        existing.setStatus(status);
        existing.setPublishAt(publishAt);
        existing.setExpiresAt(expiresAt);

        Announcement saved = repository.save(existing);

        auditService.record(
                "UPDATE",
                "announcements",
                id,
                "SUCCESS");

        return saved;
    }

    // -------------------------------------------------------------------------
    // DELETE ANNOUNCEMENT
    // -------------------------------------------------------------------------

    public void delete(UUID id) {

        Announcement existing = loadManageable(id);

        if (targetRepository.existsByAnnouncementId(id)
                || employeeTargetRepository.existsByAnnouncementId(id)) {

            throw new BadRequestException(
                    "Announcement cannot be deleted while targets exist; "
                            + "delete its targets first");
        }

        repository.delete(existing);
        repository.flush();

        auditService.record(
                "DELETE",
                "announcements",
                id,
                "SUCCESS");
    }

    // -------------------------------------------------------------------------
    // ANNOUNCEMENT VISIBILITY
    // -------------------------------------------------------------------------

    private boolean isVisibleToCurrentUser(
            Announcement announcement) {

        if (!"PUBLISHED".equals(announcement.getStatus())) {
            return false;
        }

        Instant now = Instant.now();

        if (announcement.getPublishAt() != null
                && announcement.getPublishAt().isAfter(now)) {
            return false;
        }

        if (announcement.getExpiresAt() != null
                && !announcement.getExpiresAt().isAfter(now)) {
            return false;
        }

        if ("ALL".equals(announcement.getAudienceType())) {
            return true;
        }

        Optional<Employee> profile =
                currentEmployee.findOptional();

        if (profile.isEmpty()) {
            return false;
        }

        if ("DEPARTMENT".equals(announcement.getAudienceType())) {

            UUID departmentId =
                    profile.get().getDepartmentId();

            return departmentId != null
                    && targetRepository
                    .existsByAnnouncementIdAndDepartmentId(
                            announcement.getId(),
                            departmentId);
        }

        if ("EMPLOYEE".equals(announcement.getAudienceType())) {

            return employeeTargetRepository
                    .existsByAnnouncementIdAndEmployeeId(
                            announcement.getId(),
                            profile.get().getId());
        }

        return false;
    }

    // -------------------------------------------------------------------------
    // LIST VISIBILITY CRITERIA
    // -------------------------------------------------------------------------

    private Predicate visibleTo(
            Root<Announcement> root,
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            UUID departmentId,
            UUID employeeId,
            Instant now) {

        List<Predicate> branches = new ArrayList<>();

        Predicate published =
                cb.equal(root.get("status"), "PUBLISHED");

        Predicate started =
                cb.or(
                        cb.isNull(root.get("publishAt")),
                        cb.lessThanOrEqualTo(
                                root.get("publishAt"), now));

        Predicate notExpired =
                cb.or(
                        cb.isNull(root.get("expiresAt")),
                        cb.greaterThan(
                                root.get("expiresAt"), now));

        List<Predicate> audience = new ArrayList<>();

        audience.add(
                cb.equal(root.get("audienceType"), "ALL"));

        if (departmentId != null) {

            Subquery<UUID> dept =
                    query.subquery(UUID.class);

            Root<AnnouncementTarget> target =
                    dept.from(AnnouncementTarget.class);

            dept.select(
                    target.<UUID>get("announcementId"))
                    .where(
                            cb.equal(
                                    target.get("departmentId"),
                                    departmentId));

            audience.add(
                    cb.and(
                            cb.equal(
                                    root.get("audienceType"),
                                    "DEPARTMENT"),
                            root.get("id").in(dept)));
        }

        if (employeeId != null) {

            Subquery<UUID> emp =
                    query.subquery(UUID.class);

            Root<AnnouncementEmployeeTarget> target =
                    emp.from(AnnouncementEmployeeTarget.class);

            emp.select(
                    target.<UUID>get("announcementId"))
                    .where(
                            cb.equal(
                                    target.get("employeeId"),
                                    employeeId));

            audience.add(
                    cb.and(
                            cb.equal(
                                    root.get("audienceType"),
                                    "EMPLOYEE"),
                            root.get("id").in(emp)));
        }

        branches.add(
                cb.and(
                        published,
                        started,
                        notExpired,
                        cb.or(audience.toArray(new Predicate[0]))));

        return cb.or(
                branches.toArray(new Predicate[0]));
    }

    // -------------------------------------------------------------------------
    // MANAGEMENT ACCESS
    // -------------------------------------------------------------------------

    private void enforceManageAccess(
            Announcement announcement) {

        // HR and ADMIN can manage all announcements.
        if (SecurityUtils.isPrivileged()) {
            return;
        }

        // Creator can manage their own announcement,
        // including private drafts.
        UUID currentUserId =
                SecurityUtils.currentUserIdOrNull();

        if (currentUserId != null
                && currentUserId.equals(
                        announcement.getCreatedBy())) {
            return;
        }

        // Explicit write permission allows management
        // of announcements created by other users.
        if (SecurityUtils.hasAuthority(
                "PERM_ANNOUNCEMENT_WRITE")) {
            return;
        }

        throw new AccessDeniedException(
                "Announcement management permission is required");
    }

    private void requireAnnouncementWritePermission() {

        if (!SecurityUtils.isPrivileged()
                && !SecurityUtils.hasAuthority(
                        "PERM_ANNOUNCEMENT_WRITE")) {

            throw new AccessDeniedException(
                    "Announcement management permission is required");
        }
    }

    // -------------------------------------------------------------------------
    // VALIDATIONS
    // -------------------------------------------------------------------------

    private void validateText(
            String title,
            String content) {

        if (title == null || title.isBlank()) {
            throw new BadRequestException(
                    "Announcement title is required");
        }

        if (title.length() > 255) {
            throw new BadRequestException(
                    "Title must not exceed 255 characters");
        }

        if (content == null || content.isBlank()) {
            throw new BadRequestException(
                    "Announcement content is required");
        }
    }

    private void validateAudience(String value) {

        if (!ALLOWED_AUDIENCES.contains(value)) {
            throw new BadRequestException(
                    "Invalid audience type. Allowed values: "
                            + ALLOWED_AUDIENCES);
        }
    }

    private void validateStatus(String value) {

        if (!ALLOWED_STATUSES.contains(value)) {
            throw new BadRequestException(
                    "Invalid announcement status. Allowed values: "
                            + ALLOWED_STATUSES);
        }
    }

    private void validateStatusTransition(
            String current,
            String next) {

        if (current.equals(next)) {
            return;
        }

        boolean allowed =
                ("DRAFT".equals(current)
                        && ("PUBLISHED".equals(next)
                        || "ARCHIVED".equals(next)))
                || ("PUBLISHED".equals(current)
                        && "ARCHIVED".equals(next));

        if (!allowed) {
            throw new BadRequestException(
                    "Invalid announcement status transition: "
                            + current + " -> " + next);
        }
    }

    private void validateDates(
            Instant publishAt,
            Instant expiresAt) {

        if (publishAt != null
                && expiresAt != null
                && !expiresAt.isAfter(publishAt)) {

            throw new BadRequestException(
                    "Expiry date must be after publish date");
        }
    }

    // -------------------------------------------------------------------------
    // NORMALIZATION
    // -------------------------------------------------------------------------

    private String normalize(String value) {

        if (value == null || value.isBlank()) {
            throw new BadRequestException(
                    "Required announcement field cannot be empty");
        }

        return value.trim();
    }

    private String normalizeUpper(String value) {

        if (value == null || value.isBlank()) {
            throw new BadRequestException(
                    "Required announcement field cannot be empty");
        }

        return value.trim().toUpperCase(Locale.ROOT);
    }

    // -------------------------------------------------------------------------
    // PARSING
    // -------------------------------------------------------------------------

    private UUID parseUuid(
            String raw,
            String field) {

        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "Filter '" + field
                            + "' must be a valid UUID");
        }
    }

    private Instant parseInstant(
            String raw,
            String field) {

        try {
            return Instant.parse(raw.trim());
        } catch (RuntimeException ex) {
            throw new BadRequestException(
                    "Filter '" + field
                            + "' must be a valid ISO-8601 instant");
        }
    }
}
