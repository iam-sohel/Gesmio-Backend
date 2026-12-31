package com.gesmio.platform.authorization.controller;

import com.gesmio.platform.authorization.service.PermissionService;
import com.gesmio.platform.authorization.entity.Permission;
import com.gesmio.platform.common.dto.PageResponse;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;

@RestController
@RequestMapping("/api/v1/authorization/permissions")
public class PermissionController {
    private final PermissionService service;
    public PermissionController(PermissionService service) { this.service = service; }

    @GetMapping
    public PageResponse<Permission> list(@RequestParam Map<String, String> params,
                                         @PageableDefault(size = 20) Pageable pageable) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public Permission get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Permission create(@Valid @RequestBody Permission body) { return service.create(body); }

    @PutMapping("/{id}")
    public Permission update(@PathVariable UUID id, @Valid @RequestBody Permission body) { return service.update(id, body); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.delete(id); }
}
