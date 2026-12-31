package com.gesmio.platform.support.service;

import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.QueryRequestGuard;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.support.entity.SupportTicket;
import com.gesmio.platform.support.entity.SupportTicketComment;
import com.gesmio.platform.support.repository.SupportTicketCommentRepository;
import com.gesmio.platform.support.repository.SupportTicketRepository;
import com.gesmio.platform.employees.service.CurrentEmployeeService;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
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
public class SupportTicketCommentService {
    private static final Set<String> FILTERS = Set.of("ticketId", "authorUserId", "isInternal");
    private static final Set<String> RESERVED = Set.of("page", "size", "sort");
    private final SupportTicketCommentRepository repository;
    private final SupportTicketRepository ticketRepository;
    private final AuditService auditService;
    private final CurrentEmployeeService currentEmployeeService;

    public SupportTicketCommentService(SupportTicketCommentRepository repository, SupportTicketRepository ticketRepository, AuditService auditService, CurrentEmployeeService currentEmployeeService) {
        this.repository = repository;
        this.ticketRepository = ticketRepository;
        this.auditService = auditService;
        this.currentEmployeeService = currentEmployeeService;
    }

    @Transactional(readOnly = true)
    public PageResponse<SupportTicketComment> list(Map<String, String> filters, Pageable pageable) {
        Map<String, String> safe = filters == null ? Map.of() : filters;
        QueryRequestGuard.validate(SupportTicketComment.class, safe, pageable);
        for (String key : safe.keySet()) if (!RESERVED.contains(key) && !FILTERS.contains(key))
            throw new BadRequestException("Filtering by '" + key + "' is not supported");
        Specification<SupportTicketComment> spec = (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();
            safe.forEach((key, raw) -> {
                if (RESERVED.contains(key)) return;
                if (raw == null || raw.isBlank()) throw new BadRequestException("Filter '" + key + "' cannot be empty");
                switch (key) {
                    case "ticketId", "authorUserId" -> {
                        try { predicates.add(cb.equal(root.get(key), UUID.fromString(raw.trim()))); }
                        catch (IllegalArgumentException ex) { throw new BadRequestException("Filter '" + key + "' must be a valid UUID"); }
                    }
                    case "isInternal" -> {
                        if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw))
                            throw new BadRequestException("isInternal must be true or false");
                        predicates.add(cb.equal(root.get("isInternal"), Boolean.valueOf(raw)));
                    }
                    default -> throw new BadRequestException("Unsupported filter: " + key);
                }
            });
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        if (!SecurityUtils.isPrivileged()) {
            UUID employeeId = currentEmployeeService.require().getId();
            UUID userId = SecurityUtils.currentUserId();
            spec = spec.and((root, query, cb) -> {
                var ticketSubquery = query.subquery(UUID.class);
                var ticketRoot = ticketSubquery.from(SupportTicket.class);
                ticketSubquery.select(ticketRoot.get("id")).where(
                        cb.equal(ticketRoot.get("id"), root.get("ticketId")),
                        cb.or(cb.equal(ticketRoot.get("requesterEmployeeId"), employeeId),
                              cb.equal(ticketRoot.get("assignedToUserId"), userId)));
                return cb.exists(ticketSubquery);
            });
            // Internal notes must never be visible to ordinary requesters or assigned agents.
            spec = spec.and((root, query, cb) -> cb.isFalse(root.get("isInternal")));
        }
        Page<SupportTicketComment> page = repository.findAll(spec, pageable);
        return PageResponse.of(page);
    }

    @Transactional(readOnly = true)
    public SupportTicketComment get(UUID id) {
        if (id == null) throw new BadRequestException("Support comment ID is required");
        SupportTicketComment comment = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Support comment not found: " + id));
        SupportTicket ticket = ticketRepository.findById(comment.getTicketId())
                .orElseThrow(() -> new ResourceNotFoundException("Support ticket not found"));
        if (!SecurityUtils.isPrivileged() && Boolean.TRUE.equals(comment.getIsInternal()))
            throw new ResourceNotFoundException("Support comment not found: " + id);
        if (!SecurityUtils.isPrivileged()
                && !ticket.getRequesterEmployeeId().equals(currentEmployeeService.require().getId())
                && !SecurityUtils.currentUserId().equals(ticket.getAssignedToUserId()))
            throw new ResourceNotFoundException("Support comment not found: " + id);
        return comment;
    }

    public SupportTicketComment create(SupportTicketComment request) {
        if (request == null) throw new BadRequestException("Support comment is required");
        if (request.getTicketId() == null) throw new BadRequestException("Ticket ID is required");
        SupportTicket ticket = ticketRepository.findById(request.getTicketId())
                .orElseThrow(() -> new ResourceNotFoundException("Support ticket not found: " + request.getTicketId()));
        if (!SecurityUtils.isPrivileged()
                && !ticket.getRequesterEmployeeId().equals(currentEmployeeService.require().getId())
                && !SecurityUtils.currentUserId().equals(ticket.getAssignedToUserId()))
            throw new ResourceNotFoundException("Support ticket not found: " + ticket.getId());
        String comment = request.getComment() == null ? "" : request.getComment().trim();
        if (comment.isEmpty()) throw new BadRequestException("Comment is required");
        SupportTicketComment entity = new SupportTicketComment();
        entity.setTicketId(ticket.getId());
        entity.setAuthorUserId(SecurityUtils.currentUserIdOrNull());
        entity.setComment(comment);
        // Internal visibility is privileged-only; client cannot elevate an ordinary comment.
        entity.setIsInternal(Boolean.TRUE.equals(request.getIsInternal()) && SecurityUtils.isPrivileged());
        SupportTicketComment saved = repository.save(entity);
        auditService.record("CREATE", "support_ticket_comments", saved.getId(), "SUCCESS");
        return saved;
    }

    public SupportTicketComment update(UUID id, SupportTicketComment patch) {
        throw new BadRequestException("Support comments are immutable; create a follow-up comment instead");
    }

    public void delete(UUID id) {
        throw new BadRequestException("Support comments cannot be deleted");
    }
}
