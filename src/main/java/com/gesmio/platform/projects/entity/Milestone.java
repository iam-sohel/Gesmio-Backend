
package com.gesmio.platform.projects.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "milestones")
@Getter
@Setter
@NoArgsConstructor
public class Milestone {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Project ID is required")
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @NotBlank(message = "Milestone name is required")
    @Size(max = 255, message = "Milestone name must not exceed 255 characters")
    @Column(name = "name", length = 255, nullable = false)
    private String name;

    @Size(max = 5000, message = "Description must not exceed 5000 characters")
    @Column(name = "description")
    private String description;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @NotBlank(message = "Milestone status is required")
    @Pattern(
            regexp = "^(PENDING|IN_PROGRESS|COMPLETED|CANCELLED)$",
            message = "Status must be PENDING, IN_PROGRESS, COMPLETED or CANCELLED"
    )
    @Column(name = "status", length = 255, nullable = false)
    private String status = "PENDING";

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
