
package com.gesmio.platform.employees.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "employees")
@Getter
@Setter
@NoArgsConstructor
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "designation_id")
    private UUID designationId;

    @NotBlank(message = "Employee code is required")
    @Size(max = 255, message = "Employee code must not exceed 255 characters")
    @Pattern(
            regexp = "^[A-Za-z0-9_-]+$",
            message = "Employee code can contain only letters, numbers, underscores and hyphens")
    @Column(name = "employee_code", length = 255, nullable = false, unique = true)
    private String employeeCode;

    @Column(name = "joining_date")
    private LocalDate joiningDate;

    @NotBlank(message = "Employment status is required")
    @Size(max = 255, message = "Employment status must not exceed 255 characters")
    @Pattern(
            regexp = "ACTIVE|INACTIVE|ON_LEAVE|TERMINATED",
            message = "Invalid employment status")
    @Column(name = "employment_status", length = 255, nullable = false)
    private String employmentStatus = "ACTIVE";
}
