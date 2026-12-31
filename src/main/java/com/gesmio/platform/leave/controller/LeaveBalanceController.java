package com.gesmio.platform.leave.controller;

import com.gesmio.platform.common.crud.PageResponse;
import com.gesmio.platform.leave.entity.LeaveBalance;
import com.gesmio.platform.leave.service.LeaveBalanceService;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Leave balances are read-only through this resource. Mutations must occur
 * through the leave workflow so that every debit/credit has a ledger entry.
 */
@RestController
@RequestMapping("/api/v1/leave/leave-balances")
public class LeaveBalanceController {

    private final LeaveBalanceService service;

    public LeaveBalanceController(LeaveBalanceService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<LeaveBalance> list(@RequestParam Map<String, String> params,
                                           @PageableDefault(size = 20) Pageable pageable) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public LeaveBalance get(@PathVariable UUID id) {
        return service.get(id);
    }
}
