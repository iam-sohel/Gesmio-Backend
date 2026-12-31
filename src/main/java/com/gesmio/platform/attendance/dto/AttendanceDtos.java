
package com.gesmio.platform.attendance.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class AttendanceDtos {

    private AttendanceDtos() {
    }

    /**
     * Work mode is optional and defaults to OFFICE.
     * Allowed values: OFFICE, REMOTE, HYBRID.
     */
    public record CheckInRequest(
            @Pattern(
                    regexp = "(?i)^(OFFICE|REMOTE|HYBRID)$",
                    message = "workMode must be OFFICE, REMOTE or HYBRID"
            )
            String workMode
    ) {
    }

    /**
     * Attendance adjustment request.
     */
    public record AdjustmentRequest(

            @NotNull(message = "attendanceRecordId is required")
            UUID attendanceRecordId,

            @NotBlank(message = "reason is required")
            @Size(
                    max = 255,
                    message = "reason must not exceed 255 characters"
            )
            String reason,

            Instant newCheckInAt,

            Instant newCheckOutAt
    ) {

        @jakarta.validation.constraints.AssertTrue(
                message = "At least one new attendance timestamp is required"
        )
        public boolean isAtLeastOneTimestampProvided() {
            return newCheckInAt != null || newCheckOutAt != null;
        }

        @jakarta.validation.constraints.AssertTrue(
                message = "Check-out time cannot be before check-in time"
        )
        public boolean isTimestampOrderValid() {
            return newCheckInAt == null
                    || newCheckOutAt == null
                    || !newCheckOutAt.isBefore(newCheckInAt);
        }
    }

    /**
     * Decision must be APPROVED or REJECTED.
     */
    public record AdjustmentDecision(

            @NotBlank(message = "decision is required")
            @Pattern(
                    regexp = "(?i)^(APPROVED|REJECTED)$",
                    message = "decision must be APPROVED or REJECTED"
            )
            String decision
    ) {
    }
}
