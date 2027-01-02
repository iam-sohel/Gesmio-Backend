package com.gesmio.platform.attendance.service;

import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import com.gesmio.platform.attendance.entity.AttendanceRecord;
import com.gesmio.platform.attendance.repository.AttendanceAdjustmentRepository;
import com.gesmio.platform.attendance.repository.AttendanceRecordRepository;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.service.EmployeeScopeService;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AttendanceAdjustmentService {

    private static final Set<String> RESERVED_PARAMS =
            Set.of("page", "size", "sort");

    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "attendanceRecordId",
            "requestedBy",
            "reviewedBy",
            "status",
            "reason",
            "createdAt"
    );

    private final AttendanceAdjustmentRepository repository;
    private final AttendanceRecordRepository records;
    private final EmployeeScopeService scope;

    public AttendanceAdjustmentService(
            AttendanceAdjustmentRepository repository,
            AttendanceRecordRepository records,
            EmployeeScopeService scope
    ) {
        this.repository = repository;
        this.records = records;
        this.scope = scope;
    }

    /** Organization-wide list for ADMIN/HR; scoped for anyone else (own + reporting tree). */
    public PageResponse<AttendanceAdjustment> list(
            Map<String, String> filters,
            Pageable pageable
    ) {
        if (filters == null || pageable == null) {
            throw new BadRequestException(
                    "Filters and pagination are required"
            );
        }

        QueryRequestGuard.validate(
                AttendanceAdjustment.class,
                filters,
                pageable
        );

        final Set<UUID> scopeIds = scope.readableEmployeeIds();

        Specification<AttendanceAdjustment> specification =
                (root, query, criteriaBuilder) -> {

            var predicates = new ArrayList<Predicate>();

            for (Map.Entry<String, String> entry : filters.entrySet()) {

                String field = entry.getKey();
                String value = entry.getValue();

                if (RESERVED_PARAMS.contains(field)) {
                    continue;
                }

                if (!ALLOWED_FILTERS.contains(field)) {
                    throw new BadRequestException(
                            "Filtering by '" + field + "' is not allowed"
                    );
                }

                if (value == null || value.isBlank()) {
                    throw new BadRequestException(
                            "Filter value cannot be empty: " + field
                    );
                }

                Path<?> path = root.get(field);

                predicates.add(
                        criteriaBuilder.equal(
                                path,
                                convert(path.getJavaType(), field, value)
                        )
                );
            }

            if (scopeIds != null) {
                predicates.add(recordInEmployees(root, query, criteriaBuilder, scopeIds));
            }

            return criteriaBuilder.and(
                    predicates.toArray(new Predicate[0])
            );
        };

        Page<AttendanceAdjustment> page =
                repository.findAll(specification, pageable);

        return PageResponse.of(page);
    }

    public AttendanceAdjustment get(UUID id) {

        if (id == null) {
            throw new BadRequestException(
                    "Attendance adjustment ID is required"
            );
        }

        AttendanceAdjustment adjustment = repository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Attendance adjustment not found: " + id
                        )
                );

        if (!scope.canReadEmployee(employeeOfRecord(adjustment.getAttendanceRecordId()))) {
            throw new ResourceNotFoundException(
                    "Attendance adjustment not found: " + id
            );
        }
        return adjustment;
    }

    /** The current employee's own adjustment requests (employee self-service). */
    public PageResponse<AttendanceAdjustment> myAdjustments(Employee employee, Pageable pageable) {
        return PageResponse.of(repository.findForEmployees(Set.of(employee.getId()), pageable));
    }

    /**
     * Pending adjustments the current manager may act on: direct reports only.
     * HR/Admin see every pending adjustment.
     */
    public PageResponse<AttendanceAdjustment> pendingForCurrentManager(Pageable pageable) {
        if (SecurityUtils.isPrivileged()) {
            return PageResponse.of(repository.findByStatusIgnoreCase("PENDING", pageable));
        }
        Set<UUID> reports = scope.currentDirectReportIds();
        if (reports.isEmpty()) {
            return PageResponse.of(Page.empty(pageable));
        }
        return PageResponse.of(repository.findPendingForEmployees(reports, pageable));
    }

    private UUID employeeOfRecord(UUID attendanceRecordId) {
        return records.findById(attendanceRecordId)
                .map(AttendanceRecord::getEmployeeId)
                .orElse(null);
    }

    /** attendanceRecordId IN (records whose employee is in the given set). */
    private static Predicate recordInEmployees(
            Root<AttendanceAdjustment> root,
            jakarta.persistence.criteria.CriteriaQuery<?> query,
            jakarta.persistence.criteria.CriteriaBuilder cb,
            Collection<UUID> employeeIds
    ) {
        Subquery<UUID> sub = query.subquery(UUID.class);
        Root<AttendanceRecord> r = sub.from(AttendanceRecord.class);
        sub.select(r.<UUID>get("id")).where(r.get("employeeId").in(employeeIds));
        return root.get("attendanceRecordId").in(sub);
    }

    private static Object convert(
            Class<?> target,
            String field,
            String raw
    ) {
        try {
            if (target == String.class) {
                return raw.trim();
            }

            if (target == UUID.class) {
                return UUID.fromString(raw.trim());
            }

            if (target == Instant.class) {
                return Instant.parse(raw.trim());
            }

        } catch (RuntimeException ex) {
            throw new BadRequestException(
                    "Invalid value for filter '" + field + "': " + raw
            );
        }

        throw new BadRequestException(
                "Filtering by '" + field + "' is not supported"
        );
    }
}
