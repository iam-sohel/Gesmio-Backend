package com.gesmio.platform.leave.controller;

import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.leave.service.LeavePolicyService;
import com.gesmio.platform.leave.entity.LeavePolicy;
import com.gesmio.platform.leave.dto.LeaveDtos.LeavePolicyRequest;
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
@RequestMapping("/api/v1/leave/leave-policies")
public class LeavePolicyController {
    private final LeavePolicyService service;
    public LeavePolicyController(LeavePolicyService service) { this.service = service; }

    @GetMapping
    public PageResponse<LeavePolicy> list(@RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public LeavePolicy get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LeavePolicy create(@Valid @RequestBody LeavePolicyRequest body) { return service.create(body); }

    @PutMapping("/{id}")
    public LeavePolicy update(@PathVariable UUID id, @Valid @RequestBody LeavePolicyRequest body) { return service.update(id, body); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.deactivate(id); }
}
