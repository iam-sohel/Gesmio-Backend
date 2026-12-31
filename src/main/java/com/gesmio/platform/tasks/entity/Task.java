package com.gesmio.platform.tasks.entity;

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
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "tasks")
@Getter
@Setter
@NoArgsConstructor
public class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Project ID is required")
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "milestone_id")
    private UUID milestoneId;

    @NotBlank(message = "Task title is required")
    @Size(max = 255, message = "Task title must not exceed 255 characters")
    @Column(name = "title", length = 255, nullable = false)
    private String title;

    @Size(max = 5000, message = "Task description must not exceed 5000 characters")
    @Column(name = "description", length = 5000)
    private String description;

    @NotBlank(message = "Task status is required")
    @Pattern(
            regexp = "^(TODO|IN_PROGRESS|BLOCKED|IN_REVIEW|DONE)$",
            message = "Invalid task status"
    )
    @Column(name = "status", length = 255, nullable = false)
    private String status = "TODO";

    @NotBlank(message = "Task priority is required")
    @Pattern(
            regexp = "^(LOW|MEDIUM|HIGH|URGENT)$",
            message = "Invalid task priority"
    )
    @Column(name = "priority", length = 255, nullable = false)
    private String priority = "MEDIUM";

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "created_by")
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;
}
