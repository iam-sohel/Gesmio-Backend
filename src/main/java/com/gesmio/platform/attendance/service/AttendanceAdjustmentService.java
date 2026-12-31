
package com.gesmio.platform.attendance.service;

import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import com.gesmio.platform.attendance.repository.AttendanceAdjustmentRepository;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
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

    public AttendanceAdjustmentService(
            AttendanceAdjustmentRepository repository
    ) {
        this.repository = repository;
    }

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

        return repository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Attendance adjustment not found: " + id
                        )
                );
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
