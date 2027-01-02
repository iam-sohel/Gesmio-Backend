package com.gesmio.platform.attendance.repository;

import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

    Page<AttendanceAdjustment> findByStatusIgnoreCase(String status, Pageable pageable);

    /** Adjustments whose underlying attendance record belongs to one of the given employees. */
    @Query(
            value = """
                    SELECT a FROM AttendanceAdjustment a
                    WHERE a.attendanceRecordId IN (
                        SELECT r.id FROM AttendanceRecord r WHERE r.employeeId IN :employeeIds)
                    """,
            countQuery = """
                    SELECT COUNT(a) FROM AttendanceAdjustment a
                    WHERE a.attendanceRecordId IN (
                        SELECT r.id FROM AttendanceRecord r WHERE r.employeeId IN :employeeIds)
                    """)
    Page<AttendanceAdjustment> findForEmployees(
            @Param("employeeIds") Collection<UUID> employeeIds,
            Pageable pageable);

    /** Pending adjustments for the given employees (manager approval queue). */
    @Query(
            value = """
                    SELECT a FROM AttendanceAdjustment a
                    WHERE UPPER(a.status) = 'PENDING'
                      AND a.attendanceRecordId IN (
                        SELECT r.id FROM AttendanceRecord r WHERE r.employeeId IN :employeeIds)
                    """,
            countQuery = """
                    SELECT COUNT(a) FROM AttendanceAdjustment a
                    WHERE UPPER(a.status) = 'PENDING'
                      AND a.attendanceRecordId IN (
                        SELECT r.id FROM AttendanceRecord r WHERE r.employeeId IN :employeeIds)
                    """)
    Page<AttendanceAdjustment> findPendingForEmployees(
            @Param("employeeIds") Collection<UUID> employeeIds,
            Pageable pageable);
}
