package com.gesmio.platform.employees.repository;

import com.gesmio.platform.employees.entity.ReportingRelationship;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportingRelationshipRepository extends JpaRepository<ReportingRelationship, UUID>, JpaSpecificationExecutor<ReportingRelationship> {
    Optional<ReportingRelationship> findFirstByEmployeeIdAndEffectiveToIsNull(UUID employeeId);

    /** Current reporting relationship, respecting both effective date bounds. */
    @Query("""
            select r from ReportingRelationship r
            where r.employeeId = :employeeId
              and r.effectiveFrom <= :today
              and (r.effectiveTo is null or r.effectiveTo >= :today)
            order by r.effectiveFrom desc
            """)
    List<ReportingRelationship> findActiveRelationshipsForEmployee(
            @Param("employeeId") UUID employeeId,
            @Param("today") LocalDate today);
    boolean existsByEmployeeIdOrManagerEmployeeId(UUID employeeId, UUID managerEmployeeId);

    /** Employees whose reporting relationship to this manager is in force on the given date. */
    @Query("""
            select r.employeeId from ReportingRelationship r
            where r.managerEmployeeId = :managerId
              and r.effectiveFrom <= :today
              and (r.effectiveTo is null or r.effectiveTo >= :today)
            """)
    List<UUID> findActiveDirectReportIds(@Param("managerId") UUID managerId, @Param("today") LocalDate today);
}
