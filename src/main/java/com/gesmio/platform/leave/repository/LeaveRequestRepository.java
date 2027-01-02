package com.gesmio.platform.leave.repository;

import com.gesmio.platform.leave.entity.LeaveRequest;
import java.time.LocalDate;
import java.util.Collection;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, UUID>, JpaSpecificationExecutor<LeaveRequest> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from LeaveRequest r where r.id = :id")
    java.util.Optional<LeaveRequest> findForUpdate(@Param("id") UUID id);

    Page<LeaveRequest> findByEmployeeId(UUID employeeId, Pageable pageable);
    Page<LeaveRequest> findByStatus(String status, Pageable pageable);
    Page<LeaveRequest> findByStatusAndEmployeeIdIn(String status, java.util.Collection<UUID> employeeIds, Pageable pageable);
    boolean existsByEmployeeIdAndStatusInAndStartDateLessThanEqualAndEndDateGreaterThanEqual(UUID employeeId, Collection<String> statuses, LocalDate end, LocalDate start);
}
