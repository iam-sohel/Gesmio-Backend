package com.gesmio.platform.announcements.service;

import com.gesmio.platform.announcements.entity.Announcement;
import com.gesmio.platform.announcements.entity.AnnouncementTarget;
import com.gesmio.platform.announcements.repository.AnnouncementTargetRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.organization.repository.DepartmentRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AnnouncementTargetService {
    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> FILTER_FIELDS = Set.of("announcementId", "departmentId");

    private final AnnouncementTargetRepository repository;
    private final AnnouncementService announcements;
    private final DepartmentRepository departmentRepository;
    private final AuditService auditService;

    public AnnouncementTargetService(AnnouncementTargetRepository repository,
            AnnouncementService announcements,
            DepartmentRepository departmentRepository,
            AuditService auditService) {
        this.repository = repository;
        this.announcements = announcements;
        this.departmentRepository = departmentRepository;
        this.auditService = auditService;
    }

    /**
     * Target rows reveal which departments an announcement (possibly a draft) is aimed at.
     * Callers must filter by an announcement they can manage; ADMIN/HR may list without a filter.
     */
    @Transactional(readOnly = true)
    public PageResponse<AnnouncementTarget> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(AnnouncementTarget.class, filters, pageable);
        Map<String, String> safe = filters == null ? Map.of() : filters;
        for (String key : safe.keySet()) {
            if (!RESERVED_PARAMS.contains(key) && !FILTER_FIELDS.contains(key))
                throw new BadRequestException("Filtering by '" + key + "' is not supported");
        }
        if (!SecurityUtils.isPrivileged()) {
            String raw = safe.get("announcementId");
            if (raw == null) {
                throw new AccessDeniedException("Filter by an announcement you manage to list its targets");
            }
            announcements.loadManageable(parseUuid("announcementId", raw));
        }
        Specification<AnnouncementTarget> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Map.Entry<String, String> entry : safe.entrySet()) {
                String field = entry.getKey();
                if (RESERVED_PARAMS.contains(field)) continue;
                String raw = entry.getValue();
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + field + "' cannot be empty");
                predicates.add(cb.equal(root.get(field), parseUuid(field, raw)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<AnnouncementTarget> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public AnnouncementTarget get(UUID id) {
        if (id == null) throw new BadRequestException("Announcement target ID is required");
        AnnouncementTarget target = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement target not found: " + id));
        announcements.loadManageable(target.getAnnouncementId());
        return target;
    }

    public AnnouncementTarget create(AnnouncementTarget request) {
        validateRequest(request);
        validateReferences(request.getAnnouncementId(), request.getDepartmentId());
        if (repository.existsByAnnouncementIdAndDepartmentId(request.getAnnouncementId(), request.getDepartmentId()))
            throw new BadRequestException("Announcement target already exists for this department");
        AnnouncementTarget entity = new AnnouncementTarget();
        entity.setAnnouncementId(request.getAnnouncementId());
        entity.setDepartmentId(request.getDepartmentId());
        AnnouncementTarget saved = repository.save(entity);
        auditService.record("CREATE", "announcement_targets", saved.getId(), "SUCCESS");
        return saved;
    }

    public AnnouncementTarget update(UUID id, AnnouncementTarget patch) {
        if (patch == null) throw new BadRequestException("Announcement target update request is required");
        AnnouncementTarget existing = get(id);
        UUID announcementId = patch.getAnnouncementId() == null ? existing.getAnnouncementId() : patch.getAnnouncementId();
        UUID departmentId = patch.getDepartmentId() == null ? existing.getDepartmentId() : patch.getDepartmentId();
        validateIds(announcementId, departmentId);
        validateReferences(announcementId, departmentId);
        if ((!announcementId.equals(existing.getAnnouncementId()) || !departmentId.equals(existing.getDepartmentId()))
                && repository.existsByAnnouncementIdAndDepartmentIdAndIdNot(announcementId, departmentId, id))
            throw new BadRequestException("Announcement target already exists for this department");
        existing.setAnnouncementId(announcementId);
        existing.setDepartmentId(departmentId);
        AnnouncementTarget saved = repository.save(existing);
        auditService.record("UPDATE", "announcement_targets", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        AnnouncementTarget existing = get(id);
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "announcement_targets", id, "SUCCESS");
    }

    private void validateRequest(AnnouncementTarget request) {
        if (request == null) throw new BadRequestException("Announcement target request is required");
        validateIds(request.getAnnouncementId(), request.getDepartmentId());
    }
    private void validateIds(UUID announcementId, UUID departmentId) {
        if (announcementId == null) throw new BadRequestException("Announcement ID is required");
        if (departmentId == null) throw new BadRequestException("Department ID is required");
    }
    private void validateReferences(UUID announcementId, UUID departmentId) {
        Announcement announcement = announcements.loadManageable(announcementId);
        if (!departmentRepository.existsById(departmentId))
            throw new ResourceNotFoundException("Department not found: " + departmentId);
        if (!"DEPARTMENT".equalsIgnoreCase(announcement.getAudienceType()))
            throw new BadRequestException("Department targets can only be assigned to DEPARTMENT audience announcements");
    }
    private UUID parseUuid(String field, String raw) {
        try { return UUID.fromString(raw.trim()); }
        catch (IllegalArgumentException ex) { throw new BadRequestException("Filter '" + field + "' must be a valid UUID"); }
    }
}
