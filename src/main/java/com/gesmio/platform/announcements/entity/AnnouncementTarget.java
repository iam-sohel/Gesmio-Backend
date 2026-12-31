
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

@Entity
@Table(
        name = "announcement_targets",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_announcement_target_department",
                        columnNames = {"announcement_id", "department_id"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
public class AnnouncementTarget {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Announcement ID is required")
    @Column(name = "announcement_id", nullable = false)
    private UUID announcementId;

    @NotNull(message = "Department ID is required")
    @Column(name = "department_id", nullable = false)
    private UUID departmentId;
}
