package com.gesmio.platform.attendance.controller;

import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import com.gesmio.platform.attendance.dto.AttendanceDtos.AdjustmentDecision;
import com.gesmio.platform.attendance.service.AttendanceService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import com.gesmio.platform.attendance.service.AttendanceAdjustmentService;
import com.gesmio.platform.common.dto.PageResponse;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Organization-wide adjustment list. URL rule restricts GET to ADMIN/HR; service also scopes. */
@RestController
@RequestMapping("/api/v1/attendance/attendance-adjustments")
public class AttendanceAdjustmentController {

    private final AttendanceAdjustmentService service;
    private final AttendanceService attendanceService;

    public AttendanceAdjustmentController(
            AttendanceAdjustmentService service,
            AttendanceService attendanceService
    ) {
        this.service = service;
        this.attendanceService = attendanceService;
    }

    @GetMapping
    public PageResponse<AttendanceAdjustment> list(
            @RequestParam Map<String, String> params,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return service.list(params, pageable);
    }

    @GetMapping("/{id}")
    public AttendanceAdjustment get(@PathVariable UUID id) {
        return service.get(id);
    }

    /** HR/Admin organization-wide approval/rejection endpoint. */
    @PostMapping("/{id}/decision")
    public AttendanceAdjustment decide(@PathVariable UUID id,
                                       @Valid @RequestBody AdjustmentDecision body) {
        return attendanceService.review(id, body);
    }
}
