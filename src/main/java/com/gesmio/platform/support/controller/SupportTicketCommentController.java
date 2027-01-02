package com.gesmio.platform.support.controller;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.support.service.SupportTicketCommentService;
import com.gesmio.platform.support.entity.SupportTicketComment;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/support/support-ticket-comments")
public class SupportTicketCommentController {
    private final SupportTicketCommentService service;
    public SupportTicketCommentController(SupportTicketCommentService service) { this.service = service; }

    @GetMapping
    public PageResponse<SupportTicketComment> list(@RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public SupportTicketComment get(@PathVariable UUID id) { return service.get(id); }

    /** Adds a public reply or a privileged internal note; ordinary users cannot set internal=true. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SupportTicketComment create(@Valid @RequestBody SupportTicketComment body) {
        return service.create(body);
    }
}
