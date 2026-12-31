package com.gesmio.platform.organization.repository;

import com.gesmio.platform.organization.entity.Designation;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DesignationRepository
        extends JpaRepository<Designation, UUID>,
                JpaSpecificationExecutor<Designation> {

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);

    @Query("""
            select case when count(e) > 0 then true else false end
            from Employee e
            where e.designationId = :designationId
            """)
    boolean existsEmployeeAssignment(@Param("designationId") UUID designationId);
}
