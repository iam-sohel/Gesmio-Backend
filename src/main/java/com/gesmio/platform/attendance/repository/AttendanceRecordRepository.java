
package com.gesmio.platform.attendance.repository;

import com.gesmio.platform.attendance.entity.AttendanceRecord;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttendanceRecordRepository
        extends JpaRepository<AttendanceRecord, UUID>,
                JpaSpecificationExecutor<AttendanceRecord> {

    Optional<AttendanceRecord> findByEmployeeIdAndAttendanceDate(
            UUID employeeId,
            LocalDate date
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AttendanceRecord a where a.id = :id")
    Optional<AttendanceRecord> findByIdForUpdate(
            @Param("id") UUID id
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a
            from AttendanceRecord a
            where a.employeeId = :employeeId
              and a.attendanceDate = :date
            """)
    Optional<AttendanceRecord> findForUpdate(
            @Param("employeeId") UUID employeeId,
            @Param("date") LocalDate date
    );

    Page<AttendanceRecord> findByEmployeeIdAndAttendanceDateBetween(
            UUID employeeId,
            LocalDate from,
            LocalDate to,
            Pageable pageable
    );
}
