package nl.appsource.cardserver.contracts.model;

import jakarta.validation.constraints.NotBlank;

public record CreateFeedbackRequest(
    @NotBlank String message
) {
}
