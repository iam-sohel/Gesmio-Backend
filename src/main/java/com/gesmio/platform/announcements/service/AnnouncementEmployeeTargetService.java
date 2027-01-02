package com.gesmio.platform.announcements.service;

import com.gesmio.platform.announcements.entity.Announcement;
import com.gesmio.platform.announcements.entity.AnnouncementEmployeeTarget;
import com.gesmio.platform.announcements.repository.AnnouncementEmployeeTargetRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.repository.EmployeeRepository;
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

/** Manages which employees an EMPLOYEE-audience announcement is addressed to. */
@Service
@Transactional
public class AnnouncementEmployeeTargetService {
    private static final Set<String> RESERVED_PARAMS = Set.of("page", "size", "sort");
    private static final Set<String> FILTER_FIELDS = Set.of("announcementId", "employeeId");

    private final AnnouncementEmployeeTargetRepository repository;
    private final AnnouncementService announcements;
    private final EmployeeRepository employees;
    private final AuditService auditService;

    public AnnouncementEmployeeTargetService(AnnouncementEmployeeTargetRepository repository,
            AnnouncementService announcements,
            EmployeeRepository employees,
            AuditService auditService) {
        this.repository = repository;
        this.announcements = announcements;
        this.employees = employees;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<AnnouncementEmployeeTarget> list(Map<String, String> filters, Pageable pageable) {
        QueryRequestGuard.validate(AnnouncementEmployeeTarget.class, filters, pageable);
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
        Specification<AnnouncementEmployeeTarget> spec = (root, query, cb) -> {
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
        Page<AnnouncementEmployeeTarget> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public AnnouncementEmployeeTarget get(UUID id) {
        if (id == null) throw new BadRequestException("Announcement employee target ID is required");
        AnnouncementEmployeeTarget target = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement employee target not found: " + id));
        announcements.loadManageable(target.getAnnouncementId());
        return target;
    }

    public AnnouncementEmployeeTarget create(AnnouncementEmployeeTarget request) {
        if (request == null) throw new BadRequestException("Announcement employee target request is required");
        if (request.getAnnouncementId() == null) throw new BadRequestException("Announcement ID is required");
        if (request.getEmployeeId() == null) throw new BadRequestException("Employee ID is required");
        Announcement announcement = announcements.loadManageable(request.getAnnouncementId());
        if (!"EMPLOYEE".equalsIgnoreCase(announcement.getAudienceType()))
            throw new BadRequestException("Employee targets can only be assigned to EMPLOYEE audience announcements");
        if (!employees.existsById(request.getEmployeeId()))
            throw new ResourceNotFoundException("Employee not found: " + request.getEmployeeId());
        if (repository.existsByAnnouncementIdAndEmployeeId(request.getAnnouncementId(), request.getEmployeeId()))
            throw new BadRequestException("Announcement target already exists for this employee");
        AnnouncementEmployeeTarget entity = new AnnouncementEmployeeTarget();
        entity.setAnnouncementId(request.getAnnouncementId());
        entity.setEmployeeId(request.getEmployeeId());
        AnnouncementEmployeeTarget saved = repository.save(entity);
        auditService.record("CREATE", "announcement_employee_targets", saved.getId(), "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        AnnouncementEmployeeTarget existing = get(id);
        repository.delete(existing);
        repository.flush();
        auditService.record("DELETE", "announcement_employee_targets", id, "SUCCESS");
    }

    private UUID parseUuid(String field, String raw) {
        try { return UUID.fromString(raw.trim()); }
        catch (IllegalArgumentException ex) { throw new BadRequestException("Filter '" + field + "' must be a valid UUID"); }
    }
}
