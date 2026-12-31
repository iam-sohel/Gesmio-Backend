package com.gesmio.platform.leave.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class LeaveDtos {

    private LeaveDtos() { }

    public record ApplyLeaveRequest(
            @NotNull(message = "Leave policy ID is required") UUID leavePolicyId,
            @NotNull(message = "Start date is required") LocalDate startDate,
            @NotNull(message = "End date is required") LocalDate endDate,
            @DecimalMin(value = "0.01", message = "Requested days must be greater than zero") BigDecimal requestedDays,
            @Size(max = 255, message = "Reason must not exceed 255 characters") String reason
    ) { }

    public record LeavePolicyRequest(
            @NotBlank @Size(max = 255) String code,
            @NotBlank @Size(max = 255) String name,
            @NotNull @DecimalMin("0.00") BigDecimal annualEntitlement,
            @NotNull Boolean isPaid,
            @NotNull Boolean isActive
    ) { }

    public record DecisionRequest(
            @NotBlank(message = "Decision is required")
            @Pattern(regexp = "(?i)^(APPROVED|REJECTED)$", message = "Decision must be APPROVED or REJECTED")
            String decision,
            @Size(max = 1000, message = "Comments must not exceed 1000 characters") String comments
    ) { }
}
