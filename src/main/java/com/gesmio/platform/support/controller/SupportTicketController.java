
package com.gesmio.platform.support.controller;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.support.entity.SupportTicket;
import com.gesmio.platform.support.service.SupportTicketService;

import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/support/support-tickets")
public class SupportTicketController {

    private final SupportTicketService service;

    public SupportTicketController(SupportTicketService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<SupportTicket> list(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {

        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public SupportTicket get(@PathVariable UUID id) {
        return service.get(id);
    }
}
