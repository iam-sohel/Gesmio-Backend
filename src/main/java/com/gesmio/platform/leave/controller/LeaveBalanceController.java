package com.gesmio.platform.leave.controller;

import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.leave.service.LeaveBalanceService;
import com.gesmio.platform.leave.entity.LeaveBalance;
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
@RequestMapping("/api/v1/leave/leave-balances")
public class LeaveBalanceController {
    private final LeaveBalanceService service;
    public LeaveBalanceController(LeaveBalanceService service) { this.service = service; }

    @GetMapping
    public PageResponse<LeaveBalance> list(@RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public LeaveBalance get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LeaveBalance create(@Valid @RequestBody LeaveBalance body) { return service.create(body); }

    @PutMapping("/{id}")
    public LeaveBalance update(@PathVariable UUID id, @RequestBody LeaveBalance body) { return service.update(id, body); }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) { service.delete(id); }
}
