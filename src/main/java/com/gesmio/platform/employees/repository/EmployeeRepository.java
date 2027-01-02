package com.gesmio.platform.employees.repository;

import com.gesmio.platform.employees.entity.Employee;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeRepository
        extends JpaRepository<Employee, UUID>,
        JpaSpecificationExecutor<Employee> {

    Optional<Employee> findByUserId(UUID userId);

    Page<Employee> findByIdInAndEmploymentStatusIn(Collection<UUID> ids, Collection<String> statuses, Pageable pageable);

    boolean existsByEmployeeCodeIgnoreCase(String employeeCode);

    boolean existsByEmployeeCodeIgnoreCaseAndIdNot(
            String employeeCode,
            UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Employee e where e.id = :id")
    Optional<Employee> findForUpdate(@Param("id") UUID id);
}
