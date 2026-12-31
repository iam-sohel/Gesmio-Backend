
package com.gesmio.platform.announcements.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "announcements")
@Getter
@Setter
@NoArgsConstructor
public class Announcement {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @NotBlank(message = "Announcement title is required")
    @Size(max = 255, message = "Title must not exceed 255 characters")
    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @NotBlank(message = "Announcement content is required")
    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    @NotBlank(message = "Audience type is required")
    @Size(max = 255)
    @Column(name = "audience_type", nullable = false, length = 255)
    private String audienceType = "ALL";

    @NotBlank(message = "Announcement status is required")
    @Size(max = 255)
    @Column(name = "status", nullable = false, length = 255)
    private String status = "DRAFT";

    @Column(name = "publish_at")
    private Instant publishAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
