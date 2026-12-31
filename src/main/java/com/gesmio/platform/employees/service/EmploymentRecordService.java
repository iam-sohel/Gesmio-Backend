package com.gesmio.platform.employees.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.employees.entity.EmploymentRecord;
import com.gesmio.platform.employees.repository.EmployeeRepository;
import com.gesmio.platform.employees.repository.EmploymentRecordRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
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
public class EmploymentRecordService {
    private static final Set<String> FILTERS = Set.of("employeeId", "departmentId", "designationId", "startDate", "endDate");
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private final EmploymentRecordRepository repository;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;

    public EmploymentRecordService(EmploymentRecordRepository repository, EmployeeRepository employeeRepository, AuditService auditService) {
        this.repository = repository;
        this.employeeRepository = employeeRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public PageResponse<EmploymentRecord> list(Map<String, String> filters, Pageable pageable) {
        Map<String, String> safe = filters == null ? Map.of() : filters;
        QueryRequestGuard.validate(EmploymentRecord.class, safe, pageable);
        for (String key : safe.keySet()) if (!RESERVED.contains(key) && !FILTERS.contains(key)) throw new BadRequestException("Filtering by '" + key + "' is not supported");
        Specification<EmploymentRecord> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            safe.forEach((key, raw) -> {
                if (RESERVED.contains(key)) return;
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + key + "' cannot be empty");
                try {
                    switch (key) {
                        case "employeeId", "departmentId", "designationId" -> predicates.add(cb.equal(root.get(key), UUID.fromString(raw.trim())));
                        case "startDate" -> predicates.add(cb.equal(root.get("startDate"), LocalDate.parse(raw.trim())));
                        case "endDate" -> predicates.add(cb.equal(root.get("endDate"), LocalDate.parse(raw.trim())));
                        default -> throw new BadRequestException("Unsupported filter: " + key);
                    }
                } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
                    throw new BadRequestException("Invalid value for filter '" + key + "'");
                }
            });
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<EmploymentRecord> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public EmploymentRecord get(UUID id) {
        if (id == null) throw new BadRequestException("Employment record ID is required");
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Employment record not found: " + id));
    }

    public EmploymentRecord create(EmploymentRecord request) {
        validate(request);
        EmploymentRecord entity = new EmploymentRecord();
        copyFields(request, entity);
        EmploymentRecord saved = repository.save(entity);
        auditService.record("CREATE", "employment_records", saved.getId(), "SUCCESS");
        return saved;
    }

    public EmploymentRecord update(UUID id, EmploymentRecord patch) {
        if (patch == null) throw new BadRequestException("Employment record update is required");
        EmploymentRecord entity = get(id);
        if (patch.getEmployeeId() != null) entity.setEmployeeId(patch.getEmployeeId());
        if (patch.getDepartmentId() != null) entity.setDepartmentId(patch.getDepartmentId());
        if (patch.getDesignationId() != null) entity.setDesignationId(patch.getDesignationId());
        if (patch.getStartDate() != null) entity.setStartDate(patch.getStartDate());
        if (patch.getEndDate() != null) entity.setEndDate(patch.getEndDate());
        validate(entity);
        EmploymentRecord saved = repository.save(entity);
        auditService.record("UPDATE", "employment_records", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        EmploymentRecord entity = get(id);
        repository.delete(entity);
        repository.flush();
        auditService.record("DELETE", "employment_records", id, "SUCCESS");
    }

    private void validate(EmploymentRecord entity) {
        if (entity == null) throw new BadRequestException("Employment record is required");
        if (entity.getEmployeeId() == null || !employeeRepository.existsById(entity.getEmployeeId()))
            throw new BadRequestException("A valid employee ID is required");
        if (entity.getStartDate() == null) throw new BadRequestException("Employment start date is required");
        if (entity.getEndDate() != null && entity.getEndDate().isBefore(entity.getStartDate()))
            throw new BadRequestException("Employment end date cannot be before start date");
    }
    private void copyFields(EmploymentRecord from, EmploymentRecord to) {
        to.setEmployeeId(from.getEmployeeId()); to.setDepartmentId(from.getDepartmentId());
        to.setDesignationId(from.getDesignationId()); to.setStartDate(from.getStartDate()); to.setEndDate(from.getEndDate());
    }
}
