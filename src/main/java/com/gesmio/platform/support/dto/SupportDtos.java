
package com.gesmio.platform.support.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class SupportDtos {

    private SupportDtos() {
    }

    /**
     * Support ticket creation request.
     */
    public record CreateTicketRequest(

            UUID categoryId,

            @NotBlank(message = "subject is required")
            @Size(
                    max = 255,
                    message = "subject must not exceed 255 characters"
            )
            String subject,

            @Size(
                    max = 5000,
                    message = "description must not exceed 5000 characters"
            )
            String description,

            @Pattern(
                    regexp = "(?i)^(LOW|MEDIUM|HIGH|URGENT)$",
                    message = "priority must be LOW, MEDIUM, HIGH or URGENT"
            )
            String priority

    ) {
    }

    /**
     * Support ticket comment request.
     */
    public record CommentRequest(

            @NotBlank(message = "comment is required")
            @Size(
                    max = 5000,
                    message = "comment must not exceed 5000 characters"
            )
            String comment

    ) {
    }
}
