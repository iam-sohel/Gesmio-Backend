package com.gesmio.platform.employees.repository;

import com.gesmio.platform.employees.entity.ReportingRelationship;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ReportingRelationshipRepository extends JpaRepository<ReportingRelationship, UUID>, JpaSpecificationExecutor<ReportingRelationship> {

    @Query("""
            select r from ReportingRelationship r
            where r.employeeId = :employeeId
              and r.effectiveFrom <= :today
              and (r.effectiveTo is null or r.effectiveTo >= :today)
            order by r.effectiveFrom desc
            """)
    Optional<ReportingRelationship> findActiveByEmployeeId(
            @Param("employeeId") UUID employeeId, @Param("today") LocalDate today);

    @Query("""
            select r from ReportingRelationship r
            where r.managerEmployeeId = :managerEmployeeId
              and r.effectiveFrom <= :today
              and (r.effectiveTo is null or r.effectiveTo >= :today)
            """)
    List<ReportingRelationship> findActiveByManagerEmployeeId(
            @Param("managerEmployeeId") UUID managerEmployeeId, @Param("today") LocalDate today);
}
