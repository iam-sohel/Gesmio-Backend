package com.gesmio.platform.announcements.repository;

import com.gesmio.platform.announcements.entity.AnnouncementEmployeeTarget;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AnnouncementEmployeeTargetRepository
        extends JpaRepository<AnnouncementEmployeeTarget, UUID>,
                JpaSpecificationExecutor<AnnouncementEmployeeTarget> {

    boolean existsByAnnouncementId(UUID announcementId);

    boolean existsByAnnouncementIdAndEmployeeId(UUID announcementId, UUID employeeId);
}
