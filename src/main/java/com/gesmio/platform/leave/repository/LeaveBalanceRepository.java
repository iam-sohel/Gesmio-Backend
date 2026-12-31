package com.gesmio.platform.leave.repository;

import com.gesmio.platform.leave.entity.LeaveBalance;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface LeaveBalanceRepository extends JpaRepository<LeaveBalance, UUID>, JpaSpecificationExecutor<LeaveBalance> {

    Optional<LeaveBalance> findByEmployeeIdAndLeavePolicyIdAndLeaveYear(UUID employeeId, UUID leavePolicyId, Integer leaveYear);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from LeaveBalance b where b.employeeId = :employeeId and b.leavePolicyId = :policyId and b.leaveYear = :year")
    Optional<LeaveBalance> findForUpdate(@Param("employeeId") UUID employeeId,
                                         @Param("policyId") UUID policyId,
                                         @Param("year") Integer year);
    List<LeaveBalance> findByEmployeeIdAndLeaveYear(UUID employeeId, Integer leaveYear);
}
