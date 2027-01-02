package com.gesmio.platform.attendance.controller;

import com.gesmio.platform.attendance.dto.AttendanceDtos.AdjustmentDecision;
import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import com.gesmio.platform.attendance.entity.AttendanceRecord;
import com.gesmio.platform.attendance.service.AttendanceAdjustmentService;
import com.gesmio.platform.attendance.service.AttendanceRecordService;
import com.gesmio.platform.attendance.service.AttendanceService;
import com.gesmio.platform.employees.service.EmployeeScopeService;
import com.gesmio.platform.common.dto.PageResponse;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Manager, HR and administrator attendance views and adjustment decisions.
 * Every read is scoped server-side: managers see their reporting tree, HR/Admin see everything.
 */
@RestController
@RequestMapping("/api/v1/manager")
public class ManagerAttendanceController {

    private final AttendanceService service;
    private final AttendanceRecordService records;
    private final AttendanceAdjustmentService adjustments;
    private final EmployeeScopeService employeeScope;

    public ManagerAttendanceController(
            AttendanceService service,
            AttendanceRecordService records,
            AttendanceAdjustmentService adjustments,
            EmployeeScopeService employeeScope
    ) {
        this.service = service;
        this.records = records;
        this.adjustments = adjustments;
        this.employeeScope = employeeScope;
    }

    /** Attendance records for the caller's team (reporting tree). */
    @GetMapping("/attendance-records")
    public PageResponse<AttendanceRecord> teamRecords(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        return records.list(params, pageable);
    }

    /** Adjustment requests for the caller's team (reporting tree). */
    @GetMapping("/attendance-adjustments")
    public PageResponse<AttendanceAdjustment> teamAdjustments(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        return adjustments.list(params, pageable);
    }

    /** Pending adjustments awaiting this manager's decision (direct reports; HR/Admin: all). */
    @GetMapping("/attendance-adjustments/pending")
    public PageResponse<AttendanceAdjustment> pendingAdjustments(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.ASC) Pageable pageable) {
        employeeScope.requireManagerOrPrivileged();
        return adjustments.pendingForCurrentManager(pageable);
    }

    @PostMapping("/attendance-adjustments/{id}/decision")
    public AttendanceAdjustment decide(
            @PathVariable UUID id,
            @Valid @RequestBody AdjustmentDecision body
    ) {
        employeeScope.requireManagerOrPrivileged();
        return service.review(id, body);
    }
}
