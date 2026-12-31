package com.gesmio.platform.identity.repository;

import com.gesmio.platform.identity.entity.MfaCredential;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MfaCredentialRepository extends JpaRepository<MfaCredential, UUID>, JpaSpecificationExecutor<MfaCredential> {
    Optional<MfaCredential> findByUserId(UUID userId);
    boolean existsByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MfaCredential m where m.userId = :userId")
    Optional<MfaCredential> findByUserIdForUpdate(@Param("userId") UUID userId);
}
