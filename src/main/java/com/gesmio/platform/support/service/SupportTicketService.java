package com.gesmio.platform.support.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.service.CurrentEmployeeService;
import com.gesmio.platform.support.entity.SupportTicket;
import com.gesmio.platform.support.repository.SupportCategoryRepository;
import com.gesmio.platform.support.repository.SupportTicketRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SupportTicketService {
    private static final Set<String> FILTERS = Set.of("ticketNumber", "requesterEmployeeId", "categoryId", "assignedToUserId", "priority", "status");
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final Set<String> STATUSES = Set.of("OPEN", "IN_PROGRESS", "WAITING_FOR_REQUESTER", "RESOLVED", "CLOSED");

    private final SupportTicketRepository repository;
    private final SupportCategoryRepository categoryRepository;
    private final AuditService auditService;
    private final CurrentEmployeeService currentEmployeeService;

    public SupportTicketService(SupportTicketRepository repository, SupportCategoryRepository categoryRepository, AuditService auditService, CurrentEmployeeService currentEmployeeService) {
        this.repository = repository;
        this.categoryRepository = categoryRepository;
        this.auditService = auditService;
        this.currentEmployeeService = currentEmployeeService;
    }

    @Transactional(readOnly = true)
    public PageResponse<SupportTicket> list(Map<String, String> filters, Pageable pageable) {
        Map<String, String> safe = filters == null ? Map.of() : filters;
        QueryRequestGuard.validate(SupportTicket.class, safe, pageable);
        for (String key : safe.keySet()) if (!RESERVED.contains(key) && !FILTERS.contains(key))
            throw new BadRequestException("Filtering by '" + key + "' is not supported");
        Specification<SupportTicket> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            safe.forEach((key, raw) -> {
                if (RESERVED.contains(key)) return;
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + key + "' cannot be empty");
                String value = raw.trim();
                switch (key) {
                    case "ticketNumber" -> predicates.add(cb.equal(cb.upper(root.get("ticketNumber")), value.toUpperCase(Locale.ROOT)));
                    case "requesterEmployeeId" -> predicates.add(cb.equal(root.get("requesterEmployeeId"), parseUuid(key, value)));
                    case "categoryId" -> predicates.add(cb.equal(root.get("categoryId"), parseUuid(key, value)));
                    case "assignedToUserId" -> predicates.add(cb.equal(root.get("assignedToUserId"), parseUuid(key, value)));
                    case "priority" -> predicates.add(cb.equal(root.get("priority"), normalizeEnum(key, value, PRIORITIES)));
                    case "status" -> predicates.add(cb.equal(root.get("status"), normalizeEnum(key, value, STATUSES)));
                    default -> throw new BadRequestException("Unsupported filter: " + key);
                }
            });
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        if (!SecurityUtils.isPrivileged()) {
            UUID employeeId = currentEmployeeService.require().getId();
            UUID userId = SecurityUtils.currentUserId();
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.equal(root.get("requesterEmployeeId"), employeeId),
                    cb.equal(root.get("assignedToUserId"), userId)));
        }
        Page<SupportTicket> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public SupportTicket get(UUID id) {
        if (id == null) throw new BadRequestException("Support ticket ID is required");
        SupportTicket ticket = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Support ticket not found: " + id));
        if (!SecurityUtils.isPrivileged()
                && !ticket.getRequesterEmployeeId().equals(currentEmployeeService.require().getId())
                && !SecurityUtils.currentUserId().equals(ticket.getAssignedToUserId())) {
            throw new ResourceNotFoundException("Support ticket not found: " + id);
        }
        return ticket;
    }

    public SupportTicket create(SupportTicket request) {
        if (request == null) throw new BadRequestException("Support ticket is required");
        if (request.getRequesterEmployeeId() == null) throw new BadRequestException("Requester employee ID is required");
        if (!SecurityUtils.isPrivileged()) {
            UUID ownEmployeeId = currentEmployeeService.require().getId();
            if (!ownEmployeeId.equals(request.getRequesterEmployeeId()))
                throw new BadRequestException("You can create support tickets only for your own employee profile");
            request.setRequesterEmployeeId(ownEmployeeId);
        }
        String subject = required(request.getSubject(), "Subject");
        String ticketNumber = required(request.getTicketNumber(), "Ticket number");
        if (subject.length() > 255 || ticketNumber.length() > 255) throw new BadRequestException("Subject and ticket number must not exceed 255 characters");
        if (repository.existsByTicketNumberIgnoreCase(ticketNumber)) throw new BadRequestException("Ticket number already exists");
        if (request.getCategoryId() != null && !categoryRepository.existsById(request.getCategoryId()))
            throw new BadRequestException("Support category does not exist");
        SupportTicket entity = new SupportTicket();
        entity.setTicketNumber(ticketNumber);
        entity.setRequesterEmployeeId(request.getRequesterEmployeeId());
        entity.setCategoryId(request.getCategoryId());
        entity.setSubject(subject);
        entity.setDescription(request.getDescription());
        entity.setPriority(request.getPriority() == null ? "MEDIUM" : normalizeEnum("priority", request.getPriority(), PRIORITIES));
        entity.setStatus("OPEN");
        entity.setAssignedToUserId(null);
        entity.setResolvedAt(null);
        SupportTicket saved = repository.save(entity);
        auditService.record("CREATE", "support_tickets", saved.getId(), "SUCCESS");
        return saved;
    }

    public SupportTicket update(UUID id, SupportTicket patch) {
        if (!SecurityUtils.isPrivileged()) throw new org.springframework.security.access.AccessDeniedException("Only HR or Admin can update support tickets");
        if (patch == null) throw new BadRequestException("Support ticket update is required");
        SupportTicket entity = get(id);
        // Requester, ticket number, assignee, lifecycle state and timestamps are server/workflow managed.
        if (patch.getCategoryId() != null) {
            if (!categoryRepository.existsById(patch.getCategoryId())) throw new BadRequestException("Support category does not exist");
            entity.setCategoryId(patch.getCategoryId());
        }
        if (patch.getSubject() != null) entity.setSubject(required(patch.getSubject(), "Subject"));
        if (patch.getDescription() != null) entity.setDescription(patch.getDescription());
        if (patch.getPriority() != null) entity.setPriority(normalizeEnum("priority", patch.getPriority(), PRIORITIES));
        SupportTicket saved = repository.save(entity);
        auditService.record("UPDATE", "support_tickets", id, "SUCCESS");
        return saved;
    }

    /** HR/Admin assign or reassign a ticket to a support user. */
    public SupportTicket assign(UUID id, UUID assigneeUserId) {
        if (!SecurityUtils.isPrivileged()) {
            throw new org.springframework.security.access.AccessDeniedException("Only HR or Admin can assign support tickets");
        }
        if (assigneeUserId == null) throw new BadRequestException("Assignee user ID is required");
        SupportTicket entity = get(id);
        entity.setAssignedToUserId(assigneeUserId);
        SupportTicket saved = repository.save(entity);
        auditService.record("ASSIGN", "support_tickets", id, "SUCCESS");
        return saved;
    }

    /** HR/Admin or the currently assigned support user may change the existing lifecycle status. */
    public SupportTicket changeStatus(UUID id, String requestedStatus) {
        if (requestedStatus == null || !STATUSES.contains(requestedStatus.trim().toUpperCase(Locale.ROOT))) {
            throw new BadRequestException("Invalid support ticket status. Allowed values: " + STATUSES);
        }
        SupportTicket entity = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Support ticket not found: " + id));
        boolean privileged = SecurityUtils.isPrivileged();
        boolean assignedSupportUser = SecurityUtils.currentUserId().equals(entity.getAssignedToUserId());
        if (!privileged && !assignedSupportUser) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Only HR, Admin, or the assigned support user can change ticket status");
        }
        String next = requestedStatus.trim().toUpperCase(Locale.ROOT);
        entity.setStatus(next);
        entity.setResolvedAt(("RESOLVED".equals(next) || "CLOSED".equals(next)) ? java.time.Instant.now() : null);
        SupportTicket saved = repository.save(entity);
        auditService.record("STATUS_CHANGE", "support_tickets", id, "SUCCESS");
        return saved;
    }

    public void delete(UUID id) {
        if (!SecurityUtils.isPrivileged()) throw new BadRequestException("Only support administrators can delete support tickets");
        SupportTicket entity = get(id);
        repository.delete(entity);
        repository.flush();
        auditService.record("DELETE", "support_tickets", id, "SUCCESS");
    }

    private UUID parseUuid(String field, String raw) {
        try { return UUID.fromString(raw); }
        catch (IllegalArgumentException ex) { throw new BadRequestException("Filter '" + field + "' must be a valid UUID"); }
    }
    private String normalizeEnum(String field, String raw, Set<String> allowed) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(value)) throw new BadRequestException("Invalid " + field + ": " + raw);
        return value;
    }
    private String required(String value, String label) {
        if (value == null || value.isBlank()) throw new BadRequestException(label + " is required");
        return value.trim();
    }
}
