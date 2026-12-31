
package com.gesmio.platform.announcements.controller;

import com.gesmio.platform.announcements.entity.Announcement;
import com.gesmio.platform.announcements.service.AnnouncementService;
import com.gesmio.platform.common.dto.PageResponse;

import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/announcements/announcements")
public class AnnouncementController {

    private final AnnouncementService service;

    public AnnouncementController(AnnouncementService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<Announcement> list(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {

        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public Announcement get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Announcement create(
            @Valid @RequestBody Announcement body) {

        return service.create(body);
    }

    @PutMapping("/{id}")
    public Announcement update(
            @PathVariable UUID id,
            @Valid @RequestBody Announcement body) {

        return service.update(id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
