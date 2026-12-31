package com.gesmio.platform.identity.repository;

import com.gesmio.platform.identity.entity.Session;
import java.time.Instant;
import java.util.UUID;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface SessionRepository extends JpaRepository<Session, UUID>, JpaSpecificationExecutor<Session> {

    boolean existsByTokenHashAndExpiresAtAfter(String tokenHash, Instant now);

    long deleteByUserId(UUID userId);

    long deleteByTokenHash(String tokenHash);

    long deleteByUserIdIn(Collection<UUID> userIds);
}
