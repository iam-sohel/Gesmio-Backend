package com.gesmio.platform.organization.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "designations")
@Getter
@Setter
@NoArgsConstructor
public class Designation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @NotBlank(message = "Designation title is required")
    @Size(max = 255, message = "Designation title must not exceed 255 characters")
    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @NotBlank(message = "Designation code is required")
    @Size(max = 255, message = "Designation code must not exceed 255 characters")
    @Pattern(
            regexp = "^[A-Za-z0-9_-]+$",
            message = "Designation code can contain only letters, numbers, underscores and hyphens")
    @Column(name = "code", nullable = false, length = 255, unique = true)
    private String code;
}
