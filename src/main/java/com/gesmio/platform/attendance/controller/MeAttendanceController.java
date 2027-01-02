
package com.gesmio.platform.attendance.controller;

import com.gesmio.platform.attendance.dto.AttendanceDtos.AdjustmentRequest;
import com.gesmio.platform.attendance.dto.AttendanceDtos.CheckInRequest;
import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import com.gesmio.platform.attendance.entity.AttendanceRecord;
import com.gesmio.platform.attendance.service.AttendanceAdjustmentService;
import com.gesmio.platform.attendance.service.AttendanceService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.employees.service.CurrentEmployeeService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/attendance")
public class MeAttendanceController {

    private static final int MAX_HISTORY_DAYS = 366;

    private final AttendanceService service;
    private final AttendanceAdjustmentService adjustments;
    private final CurrentEmployeeService currentEmployee;

    public MeAttendanceController(
            AttendanceService service,
            AttendanceAdjustmentService adjustments,
            CurrentEmployeeService currentEmployee
    ) {
        this.service = service;
        this.adjustments = adjustments;
        this.currentEmployee = currentEmployee;
    }

    @PostMapping("/check-in")
    @ResponseStatus(HttpStatus.CREATED)
    public AttendanceRecord checkIn(
            @Valid @RequestBody(required = false) CheckInRequest body
    ) {
        String workMode = body != null ? body.workMode() : null;

        return service.checkIn(
                currentEmployee.require(),
                workMode
        );
    }

    @PostMapping("/check-out")
    public AttendanceRecord checkOut() {
        return service.checkOut(currentEmployee.require());
    }

    @GetMapping
    public PageResponse<AttendanceRecord> history(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate from,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate to,

            @PageableDefault(
                    size = 31,
                    sort = "attendanceDate",
                    direction = Sort.Direction.DESC
            )
            Pageable pageable
    ) {
        LocalDate today = service.today();

        LocalDate start = from != null
                ? from
                : today.withDayOfMonth(1);

        LocalDate end = to != null
                ? to
                : today;

        if (start.isAfter(end)) {
            throw new BadRequestException(
                    "The 'from' date cannot be after the 'to' date"
            );
        }

        if (start.isAfter(today)) {
            throw new BadRequestException(
                    "Attendance history cannot start in the future"
            );
        }

        if (end.isAfter(today)) {
            throw new BadRequestException(
                    "Attendance history cannot end in the future"
            );
        }

        if (java.time.temporal.ChronoUnit.DAYS.between(start, end)
                >= MAX_HISTORY_DAYS) {
            throw new BadRequestException(
                    "Attendance history range cannot exceed 366 days"
            );
        }

        return service.history(
                currentEmployee.require(),
                start,
                end,
                pageable
        );
    }

    @PostMapping("/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    public AttendanceAdjustment requestAdjustment(
            @Valid @RequestBody AdjustmentRequest body
    ) {
        return service.requestAdjustment(
                currentEmployee.require(),
                body
        );
    }

    /** The caller's own attendance adjustment requests and their statuses. */
    @GetMapping("/adjustments")
    public PageResponse<AttendanceAdjustment> myAdjustments(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable
    ) {
        return adjustments.myAdjustments(currentEmployee.require(), pageable);
    }
}
