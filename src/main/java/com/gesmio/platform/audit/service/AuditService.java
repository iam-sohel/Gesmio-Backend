package com.gesmio.platform.audit.service;

import com.gesmio.platform.audit.entity.AuditLog;
import com.gesmio.platform.audit.repository.AuditLogRepository;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Writes append-only audit_logs rows. Actor and request metadata come from trusted server context. */
@Service
public class AuditService {

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    /** Joins the caller's transaction; the audit row rolls back with the business change. */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(String action, String entityType, UUID entityId, String outcome) {
        save(action, entityType, entityId, outcome, null);
    }

    /** Own transaction; intended for security failures that must survive caller rollback. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependent(
            String action, String entityType, UUID entityId, String outcome, UUID actorOverride) {
        save(action, entityType, entityId, outcome, actorOverride);
    }

    private void save(
            String action, String entityType, UUID entityId, String outcome, UUID actorOverride) {
        requireText(action, "Audit action", 255);
        requireText(entityType, "Audit entity type", 255);
        requireText(outcome, "Audit outcome", 255);

        AuditLog log = new AuditLog();
        log.setActorUserId(actorOverride != null ? actorOverride : SecurityUtils.currentUserIdOrNull());
        log.setAction(action.trim());
        log.setEntityType(entityType.trim());
        log.setEntityId(entityId);
        log.setOutcome(outcome.trim());

        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            String requestId = request.getHeader("X-Request-Id");
            log.setRequestId(
                    requestId != null && !requestId.isBlank() && requestId.length() <= 255
                            ? requestId.trim()
                            : UUID.randomUUID().toString());

            String userAgent = request.getHeader("User-Agent");
            if (userAgent != null) {
                log.setUserAgent(userAgent.length() > 255 ? userAgent.substring(0, 255) : userAgent);
            }

            try {
                String remoteAddress = request.getRemoteAddr();
                if (remoteAddress != null && !remoteAddress.isBlank()) {
                    log.setIpAddress(InetAddress.getByName(remoteAddress));
                }
            } catch (Exception ignored) {
                // Invalid/unavailable remote address is intentionally stored as null.
            }
        }

        repository.save(log);
    }

    private void requireText(String value, String label, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(label + " is required");
        }
        if (value.trim().length() > maxLength) {
            throw new BadRequestException(label + " must not exceed " + maxLength + " characters");
        }
    }
}
