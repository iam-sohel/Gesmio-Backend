
package com.gesmio.platform.projects.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "projects")
@Getter
@Setter
@NoArgsConstructor
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "product_id")
    private UUID productId;

    @NotBlank(message = "Project code is required")
    @Size(max = 255, message = "Project code must not exceed 255 characters")
    @Pattern(
            regexp = "^[A-Za-z0-9_-]+$",
            message = "Project code can contain only letters, numbers, hyphens and underscores"
    )
    @Column(name = "code", length = 255, unique = true)
    private String code;

    @NotBlank(message = "Project name is required")
    @Size(max = 255, message = "Project name must not exceed 255 characters")
    @Column(name = "name", length = 255)
    private String name;

    @Size(max = 5000, message = "Description must not exceed 5000 characters")
    @Column(name = "description")
    private String description;

    @NotBlank(message = "Project status is required")
    @Pattern(
            regexp = "^(PLANNED|IN_PROGRESS|ON_HOLD|COMPLETED|CANCELLED)$",
            message = "Invalid project status"
    )
    @Column(name = "status", length = 255)
    private String status = "PLANNED";

    @Column(name = "owner_employee_id")
    private UUID ownerEmployeeId;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;
}
