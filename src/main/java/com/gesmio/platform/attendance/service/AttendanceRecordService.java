
package com.gesmio.platform.attendance.service;

import com.gesmio.platform.attendance.entity.AttendanceRecord;
import com.gesmio.platform.attendance.repository.AttendanceRecordRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Instant;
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
@Transactional(readOnly = true)
public class AttendanceRecordService {

    private static final Set<String> RESERVED_PARAMS =
            Set.of("page", "size", "sort");

    private static final Set<String> ALLOWED_FILTERS = Set.of(
            "employeeId",
            "attendanceDate",
            "workMode",
            "status"
    );

    private final AttendanceRecordRepository repository;

    public AttendanceRecordService(
            AttendanceRecordRepository repository,
            AuditService auditService
    ) {
        this.repository = repository;
    }

    public PageResponse<AttendanceRecord> list(
            Map<String, String> filters,
            Pageable pageable
    ) {
        QueryRequestGuard.validate(
                AttendanceRecord.class,
                filters,
                pageable
        );
        Map<String, String> safeFilters = filters == null ? Map.of() : filters;

        Specification<AttendanceRecord> specification =
                (root, query, criteriaBuilder) -> {

            var predicates = new ArrayList<Predicate>();

            for (Map.Entry<String, String> entry : safeFilters.entrySet()) {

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

                Path<?> path = root.get(field);

                predicates.add(
                        criteriaBuilder.equal(
                                path,
                                convert(path.getJavaType(), field, value)
                        )
                );
            }

            return criteriaBuilder.and(
                    predicates.toArray(new Predicate[0])
            );
        };

        Page<AttendanceRecord> page =
                repository.findAll(specification, pageable);

        return PageResponse.of(page);
    }

    public AttendanceRecord get(UUID id) {

        if (id == null) {
            throw new BadRequestException(
                    "Attendance record ID is required"
            );
        }

        return repository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Attendance record not found: " + id
                        )
                );
    }

    private static Object convert(
            Class<?> target,
            String field,
            String raw
    ) {
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException(
                    "Filter value cannot be empty: " + field
            );
        }

        try {
            if (target == String.class) {
                return raw.trim();
            }

            if (target == UUID.class) {
                return UUID.fromString(raw.trim());
            }

            if (target == LocalDate.class) {
                return LocalDate.parse(raw.trim());
            }

            if (target == Instant.class) {
                return Instant.parse(raw.trim());
            }

            if (target == Integer.class || target == int.class) {
                return Integer.valueOf(raw.trim());
            }

            if (target == Long.class || target == long.class) {
                return Long.valueOf(raw.trim());
            }

            if (target == BigDecimal.class) {
                return new BigDecimal(raw.trim());
            }

            if (target == Boolean.class || target == boolean.class) {
                if (!"true".equalsIgnoreCase(raw)
                        && !"false".equalsIgnoreCase(raw)) {
                    throw new IllegalArgumentException(
                            "Expected true or false"
                    );
                }

                return Boolean.valueOf(raw);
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
