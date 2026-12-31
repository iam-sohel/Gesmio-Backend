package com.gesmio.platform.attendance.repository;

import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AttendanceAdjustmentRepository extends JpaRepository<AttendanceAdjustment, UUID>, JpaSpecificationExecutor<AttendanceAdjustment> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AttendanceAdjustment a where a.id = :id")
    java.util.Optional<AttendanceAdjustment> findForUpdate(@Param("id") UUID id);
}
