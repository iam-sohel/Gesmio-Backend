package com.gesmio.platform.announcements.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Targets an EMPLOYEE-audience announcement at one employee. Added as a new table so the existing
 * department-target table and its constraints are left untouched (additive schema change only).
 */
@Entity
@Table(
        name = "announcement_employee_targets",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_announcement_employee_target",
                        columnNames = {"announcement_id", "employee_id"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
public class AnnouncementEmployeeTarget {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Announcement ID is required")
    @Column(name = "announcement_id", nullable = false)
    private UUID announcementId;

    @NotNull(message = "Employee ID is required")
    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;
}
