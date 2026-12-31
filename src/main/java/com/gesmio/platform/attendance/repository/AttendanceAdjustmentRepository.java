
package com.gesmio.platform.attendance.repository;

import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttendanceAdjustmentRepository
        extends JpaRepository<AttendanceAdjustment, UUID>,
                JpaSpecificationExecutor<AttendanceAdjustment> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM AttendanceAdjustment a
            WHERE a.id = :id
            """)
    Optional<AttendanceAdjustment> findForUpdate(
            @Param("id") UUID id
    );

    boolean existsByAttendanceRecordIdAndStatusIgnoreCase(
            UUID attendanceRecordId,
            String status
    );
}
