package com.gesmio.platform.organization.repository;

import com.gesmio.platform.organization.entity.Department;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DepartmentRepository
        extends JpaRepository<Department, UUID>,
                JpaSpecificationExecutor<Department> {

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);

    List<Department> findByParentDepartmentId(UUID parentDepartmentId);

    boolean existsByParentDepartmentId(UUID parentDepartmentId);

    @Query("""
            select case when count(e) > 0 then true else false end
            from Employee e
            where e.departmentId = :departmentId
            """)
    boolean existsEmployeeAssignment(@Param("departmentId") UUID departmentId);
}
