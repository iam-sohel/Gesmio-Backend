package com.gesmio.platform.employees.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.employees.entity.ReportingRelationship;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.repository.ReportingRelationshipRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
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
public class ReportingRelationshipService {
    private static final Set<String> FILTERS = Set.of("employeeId", "managerEmployeeId", "effectiveFrom", "effectiveTo");
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private final ReportingRelationshipRepository repository;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;

    public ReportingRelationshipService(ReportingRelationshipRepository repository, EmployeeRepository employeeRepository, AuditService auditService) {
        this.repository = repository;
        this.employeeRepository = employeeRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<ReportingRelationship> list(Map<String, String> filters, Pageable pageable) {
        Map<String, String> safe = filters == null ? Map.of() : filters;
        QueryRequestGuard.validate(ReportingRelationship.class, safe, pageable);
        for (String key : safe.keySet()) if (!RESERVED.contains(key) && !FILTERS.contains(key)) throw new BadRequestException("Filtering by '" + key + "' is not supported");
        Specification<ReportingRelationship> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            safe.forEach((key, raw) -> {
                if (RESERVED.contains(key)) return;
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + key + "' cannot be empty");
                try {
                    switch (key) {
                        case "employeeId", "managerEmployeeId" -> predicates.add(cb.equal(root.get(key), UUID.fromString(raw.trim())));
                        case "effectiveFrom" -> predicates.add(cb.equal(root.get("effectiveFrom"), LocalDate.parse(raw.trim())));
                        case "effectiveTo" -> predicates.add(cb.equal(root.get("effectiveTo"), LocalDate.parse(raw.trim())));
                        default -> throw new BadRequestException("Unsupported filter: " + key);
                    }
                } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
                    throw new BadRequestException("Invalid value for filter '" + key + "'");
                }
            });
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<ReportingRelationship> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public ReportingRelationship get(UUID id) {
        if (id == null) throw new BadRequestException("Reporting relationship ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Reporting relationship not found: " + id));
    }

    public ReportingRelationship create(ReportingRelationship request) {
        validate(request);
        if (request.getEffectiveTo() == null && repository.findFirstByEmployeeIdAndEffectiveToIsNull(request.getEmployeeId()).isPresent())
            throw new BadRequestException("Employee already has an active reporting relationship");
        ensureNoCycle(request.getEmployeeId(), request.getManagerEmployeeId(), null);
        ReportingRelationship entity = new ReportingRelationship();
        copyFields(request, entity);
        ReportingRelationship saved = repository.save(entity);
        auditService.record("CREATE", "reporting_relationships", saved.getId(), "SUCCESS");
        return saved;
    }

    public ReportingRelationship update(UUID id, ReportingRelationship patch) {
        if (patch == null) throw new BadRequestException("Reporting relationship update is required");
        ReportingRelationship entity = get(id);
        if (patch.getEmployeeId() != null) entity.setEmployeeId(patch.getEmployeeId());
        if (patch.getManagerEmployeeId() != null) entity.setManagerEmployeeId(patch.getManagerEmployeeId());
        if (patch.getEffectiveFrom() != null) entity.setEffectiveFrom(patch.getEffectiveFrom());
        if (patch.getEffectiveTo() != null) entity.setEffectiveTo(patch.getEffectiveTo());
        validate(entity);
        if (entity.getEffectiveTo() == null) {
            var active = repository.findFirstByEmployeeIdAndEffectiveToIsNull(entity.getEmployeeId());
            if (active.isPresent() && !active.get().getId().equals(id))
                throw new BadRequestException("Employee already has an active reporting relationship");
            ensureNoCycle(entity.getEmployeeId(), entity.getManagerEmployeeId(), id);
        }
        ReportingRelationship saved = repository.save(entity);
        auditService.record("UPDATE", "reporting_relationships", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        ReportingRelationship entity = get(id);
        repository.delete(entity);
        repository.flush();
        auditService.record("DELETE", "reporting_relationships", id, "SUCCESS");
    }

    private void validate(ReportingRelationship entity) {
        if (entity == null) throw new BadRequestException("Reporting relationship is required");
        if (entity.getEmployeeId() == null || !employeeRepository.existsById(entity.getEmployeeId()))
            throw new BadRequestException("A valid employee ID is required");
        if (entity.getManagerEmployeeId() == null || !employeeRepository.existsById(entity.getManagerEmployeeId()))
            throw new BadRequestException("A valid manager employee ID is required");
        if (entity.getEmployeeId().equals(entity.getManagerEmployeeId()))
            throw new BadRequestException("An employee cannot report to themselves");
        if (entity.getEffectiveFrom() == null) throw new BadRequestException("Effective from date is required");
        if (entity.getEffectiveTo() != null && entity.getEffectiveTo().isBefore(entity.getEffectiveFrom()))
            throw new BadRequestException("Effective to date cannot be before effective from date");
    }

    private void ensureNoCycle(UUID employeeId, UUID managerId, UUID currentId) {
        Set<UUID> visited = new HashSet<>();
        UUID cursor = managerId;
        while (cursor != null) {
            if (cursor.equals(employeeId)) throw new BadRequestException("Reporting relationship would create a management cycle");
            if (!visited.add(cursor)) throw new BadRequestException("Existing reporting hierarchy contains a cycle");
            var next = repository.findFirstByEmployeeIdAndEffectiveToIsNull(cursor);
            if (next.isEmpty() || (currentId != null && next.get().getId().equals(currentId))) break;
            cursor = next.get().getManagerEmployeeId();
        }
    }

    private void copyFields(ReportingRelationship from, ReportingRelationship to) {
        to.setEmployeeId(from.getEmployeeId()); to.setManagerEmployeeId(from.getManagerEmployeeId());
        to.setEffectiveFrom(from.getEffectiveFrom()); to.setEffectiveTo(from.getEffectiveTo());
    }
}
