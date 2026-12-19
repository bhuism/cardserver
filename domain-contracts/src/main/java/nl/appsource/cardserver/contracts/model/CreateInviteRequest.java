package nl.appsource.cardserver.contracts.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateInviteRequest(
    @NotBlank @Size(min = 5, max = 255) String searchString
) {
}
