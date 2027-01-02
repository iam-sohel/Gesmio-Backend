
package com.gesmio.platform.attendance.service;

import com.gesmio.platform.attendance.dto.AttendanceDtos.AdjustmentDecision;
import com.gesmio.platform.attendance.dto.AttendanceDtos.AdjustmentRequest;
import com.gesmio.platform.attendance.entity.AttendanceAdjustment;
import com.gesmio.platform.attendance.entity.AttendanceRecord;
import com.gesmio.platform.attendance.repository.AttendanceAdjustmentRepository;
import com.gesmio.platform.attendance.repository.AttendanceRecordRepository;
import com.gesmio.platform.audit.service.AuditService;
import com.gesmio.platform.common.dto.PageResponse;
import com.gesmio.platform.common.exception.BadRequestException;
import com.gesmio.platform.common.exception.BusinessException;
import com.gesmio.platform.common.exception.ConflictException;
import com.gesmio.platform.common.exception.ResourceNotFoundException;
import com.gesmio.platform.common.security.SecurityUtils;
import com.gesmio.platform.employees.entity.Employee;
import com.gesmio.platform.employees.service.EmployeeScopeService;
import com.gesmio.platform.notifications.service.NotificationPublisher;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AttendanceService {

    private static final String STATUS_PRESENT = "PRESENT";
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_APPROVED = "APPROVED";
    private static final String STATUS_REJECTED = "REJECTED";

    private static final int MAX_REASON_LENGTH = 255;

    private final AttendanceRecordRepository records;
    private final AttendanceAdjustmentRepository adjustments;
    private final NotificationPublisher notifications;
    private final AuditService audit;
    private final EmployeeScopeService scope;
    private final ZoneId zone;

    public AttendanceService(
            AttendanceRecordRepository records,
            AttendanceAdjustmentRepository adjustments,
            NotificationPublisher notifications,
            AuditService audit,
            EmployeeScopeService scope,
            @Value("${app.timezone}") String timezone
    ) {
        this.records = records;
        this.adjustments = adjustments;
        this.notifications = notifications;
        this.audit = audit;
        this.scope = scope;
        this.zone = ZoneId.of(timezone);
    }

    public LocalDate today() {
        return LocalDate.now(zone);
    }

    public AttendanceRecord checkIn(Employee employee, String workMode) {

        validateEmployee(employee);

        LocalDate attendanceDate = today();
        String normalizedWorkMode = normalizeWorkMode(workMode);

        if (records.findByEmployeeIdAndAttendanceDate(
                employee.getId(), attendanceDate).isPresent()) {
            throw new ConflictException("Already checked in today");
        }

        AttendanceRecord record = new AttendanceRecord();
        record.setEmployeeId(employee.getId());
        record.setAttendanceDate(attendanceDate);
        record.setWorkMode(normalizedWorkMode);
        record.setCheckInAt(Instant.now());
        record.setStatus(STATUS_PRESENT);
        record.setTotalWorkMinutes(null);

        try {
            AttendanceRecord saved = records.saveAndFlush(record);
            audit.record(
                    "ATTENDANCE_CHECK_IN",
                    "attendance_records",
                    saved.getId(),
                    "SUCCESS"
            );
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Already checked in today");
        }
    }

    public AttendanceRecord checkOut(Employee employee) {

        validateEmployee(employee);

        AttendanceRecord record = records.findForUpdate(
                employee.getId(),
                today()
        ).orElseThrow(() ->
                new BusinessException("You have not checked in today")
        );

        if (record.getCheckOutAt() != null) {
            throw new ConflictException("Already checked out today");
        }

        if (record.getCheckInAt() == null) {
            throw new BusinessException(
                    "Attendance record has no check-in timestamp; request an HR correction"
            );
        }

        Instant checkOutAt = Instant.now();

        if (checkOutAt.isBefore(record.getCheckInAt())) {
            throw new BusinessException(
                    "Check-out time cannot be before check-in time"
            );
        }

        record.setCheckOutAt(checkOutAt);
        record.setTotalWorkMinutes(
                calculateMinutes(record.getCheckInAt(), checkOutAt)
        );

        audit.record(
                "ATTENDANCE_CHECK_OUT",
                "attendance_records",
                record.getId(),
                "SUCCESS"
        );

        return record;
    }

    @Transactional(readOnly = true)
    public PageResponse<AttendanceRecord> history(
            Employee employee,
            LocalDate from,
            LocalDate to,
            Pageable pageable
    ) {
        validateEmployee(employee);

        if (from == null || to == null) {
            throw new BadRequestException(
                    "From date and to date are required"
            );
        }

        if (from.isAfter(to)) {
            throw new BadRequestException(
                    "From date cannot be after to date"
            );
        }

        if (pageable == null) {
            throw new BadRequestException("Pagination is required");
        }

        return PageResponse.of(
                records.findByEmployeeIdAndAttendanceDateBetween(
                        employee.getId(),
                        from,
                        to,
                        pageable
                )
        );
    }

    public AttendanceAdjustment requestAdjustment(
            Employee employee,
            AdjustmentRequest dto
    ) {
        validateEmployee(employee);

        if (dto == null || dto.attendanceRecordId() == null) {
            throw new BadRequestException(
                    "Attendance record ID is required"
            );
        }

        String reason = normalizeReason(dto.reason());

        if (dto.newCheckInAt() == null
                && dto.newCheckOutAt() == null) {
            throw new BadRequestException(
                    "Provide newCheckInAt and/or newCheckOutAt"
            );
        }

        AttendanceRecord record = records.findByIdForUpdate(
                dto.attendanceRecordId()
        ).orElseThrow(() ->
                new ResourceNotFoundException("Attendance record not found")
        );

        if (!record.getEmployeeId().equals(employee.getId())) {
            throw new ResourceNotFoundException("Attendance record not found");
        }

        if (adjustments.existsByAttendanceRecordIdAndStatusIgnoreCase(
                record.getId(), STATUS_PENDING)) {
            throw new ConflictException(
                    "A pending adjustment already exists for this attendance record"
            );
        }

        Instant effectiveCheckIn = dto.newCheckInAt() != null
                ? dto.newCheckInAt()
                : record.getCheckInAt();

        Instant effectiveCheckOut = dto.newCheckOutAt() != null
                ? dto.newCheckOutAt()
                : record.getCheckOutAt();

        validateAttendanceTimes(effectiveCheckIn, effectiveCheckOut);

        AttendanceAdjustment adjustment = new AttendanceAdjustment();
        adjustment.setAttendanceRecordId(record.getId());
        adjustment.setRequestedBy(SecurityUtils.currentUserId());
        adjustment.setReason(reason);
        adjustment.setOldCheckInAt(record.getCheckInAt());
        adjustment.setOldCheckOutAt(record.getCheckOutAt());
        adjustment.setNewCheckInAt(dto.newCheckInAt());
        adjustment.setNewCheckOutAt(dto.newCheckOutAt());
        adjustment.setStatus(STATUS_PENDING);

        try {
            adjustment = adjustments.saveAndFlush(adjustment);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    "A pending adjustment already exists for this attendance record"
            );
        }

        audit.record(
                "ATTENDANCE_ADJUST_REQUEST",
                "attendance_adjustments",
                adjustment.getId(),
                "SUCCESS"
        );

        return adjustment;
    }

    public AttendanceAdjustment review(
            UUID adjustmentId,
            AdjustmentDecision dto
    ) {
        if (adjustmentId == null) {
            throw new BadRequestException("Adjustment ID is required");
        }

        if (dto == null || dto.decision() == null
                || dto.decision().isBlank()) {
            throw new BadRequestException("Decision is required");
        }

        String decision = dto.decision()
                .trim()
                .toUpperCase(Locale.ROOT);

        if (!STATUS_APPROVED.equals(decision)
                && !STATUS_REJECTED.equals(decision)) {
            throw new BadRequestException(
                    "Decision must be APPROVED or REJECTED"
            );
        }

        UUID reviewer = SecurityUtils.currentUserId();

        AttendanceAdjustment adjustment = adjustments.findForUpdate(
                adjustmentId
        ).orElseThrow(() ->
                new ResourceNotFoundException("Adjustment not found")
        );

        if (!STATUS_PENDING.equalsIgnoreCase(adjustment.getStatus())) {
            throw new ConflictException(
                    "Adjustment already " + adjustment.getStatus()
            );
        }

        // Approval authority: HR/Admin, or the employee's active direct manager.
        // A manager may not decide adjustments belonging to someone outside their direct reports.
        AttendanceRecord subject = records.findById(adjustment.getAttendanceRecordId())
                .orElseThrow(() -> new ResourceNotFoundException("Attendance record not found"));
        if (!SecurityUtils.isPrivileged()
                && !scope.isDirectReportOfCurrentUser(subject.getEmployeeId())) {
            throw new AccessDeniedException(
                    "Only the direct manager, HR or an admin can decide this adjustment"
            );
        }

        if (reviewer.equals(adjustment.getRequestedBy())
                && !SecurityUtils.hasRole("ADMIN")) {
            throw new BusinessException(
                    "You cannot review your own adjustment"
            );
        }

        if (STATUS_APPROVED.equals(decision)) {

            AttendanceRecord record = records.findByIdForUpdate(
                    adjustment.getAttendanceRecordId()
            ).orElseThrow(() ->
                    new ResourceNotFoundException("Attendance record not found")
            );

            if (!sameInstant(
                    record.getCheckInAt(),
                    adjustment.getOldCheckInAt())
                    || !sameInstant(
                    record.getCheckOutAt(),
                    adjustment.getOldCheckOutAt())) {
                throw new ConflictException(
                        "Attendance record changed after the adjustment was requested"
                );
            }

            Instant effectiveCheckIn =
                    adjustment.getNewCheckInAt() != null
                            ? adjustment.getNewCheckInAt()
                            : record.getCheckInAt();

            Instant effectiveCheckOut =
                    adjustment.getNewCheckOutAt() != null
                            ? adjustment.getNewCheckOutAt()
                            : record.getCheckOutAt();

            validateAttendanceTimes(
                    effectiveCheckIn,
                    effectiveCheckOut
            );

            record.setCheckInAt(effectiveCheckIn);
            record.setCheckOutAt(effectiveCheckOut);

            if (effectiveCheckIn != null && effectiveCheckOut != null) {
                record.setTotalWorkMinutes(
                        calculateMinutes(
                                effectiveCheckIn,
                                effectiveCheckOut
                        )
                );
            } else {
                record.setTotalWorkMinutes(null);
            }
        }

        adjustment.setStatus(decision);
        adjustment.setReviewedBy(reviewer);

        notifications.notify(
                adjustment.getRequestedBy(),
                "ATTENDANCE_ADJUSTMENT",
                "Attendance adjustment " + decision.toLowerCase(Locale.ROOT),
                adjustment.getReason(),
                "attendance_adjustments",
                adjustment.getId()
        );

        audit.record(
                "ATTENDANCE_ADJUST_" + decision,
                "attendance_adjustments",
                adjustment.getId(),
                "SUCCESS"
        );

        return adjustment;
    }

    private static void validateEmployee(Employee employee) {
        if (employee == null || employee.getId() == null) {
            throw new BadRequestException("Valid employee is required");
        }
    }

    private static String normalizeWorkMode(String workMode) {

        if (workMode == null || workMode.isBlank()) {
            return "OFFICE";
        }

        String normalized = workMode.trim().toUpperCase(Locale.ROOT);

        if (!normalized.equals("OFFICE")
                && !normalized.equals("REMOTE")
                && !normalized.equals("HYBRID")) {
            throw new BadRequestException(
                    "Work mode must be OFFICE, REMOTE or HYBRID"
            );
        }

        return normalized;
    }

    private static String normalizeReason(String reason) {

        if (reason == null || reason.isBlank()) {
            throw new BadRequestException(
                    "Adjustment reason is required"
            );
        }

        String normalized = reason.trim();

        if (normalized.length() > MAX_REASON_LENGTH) {
            throw new BadRequestException(
                    "Adjustment reason must not exceed 255 characters"
            );
        }

        return normalized;
    }

    private static void validateAttendanceTimes(
            Instant checkIn,
            Instant checkOut
    ) {
        if (checkIn != null && checkOut != null
                && checkOut.isBefore(checkIn)) {
            throw new BadRequestException(
                    "Check-out time cannot be before check-in time"
            );
        }
    }

    private static boolean sameInstant(Instant first, Instant second) {
        return first == null ? second == null : first.equals(second);
    }

    private static int calculateMinutes(Instant from, Instant to) {

        if (from == null || to == null || to.isBefore(from)) {
            throw new BadRequestException(
                    "Invalid attendance time range"
            );
        }

        long minutes = Duration.between(from, to).toMinutes();

        if (minutes > Integer.MAX_VALUE) {
            throw new BadRequestException(
                    "Attendance duration exceeds supported limit"
            );
        }

        return Math.toIntExact(minutes);
    }
}
