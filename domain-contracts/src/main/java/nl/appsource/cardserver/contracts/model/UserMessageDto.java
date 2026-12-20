package nl.appsource.cardserver.contracts.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;

public record UserMessageDto(
    String senderId,
    @NotEmpty Set<String> recipients,
    @NotBlank String message
) {

    public UserMessageDto {
        recipients = recipients == null ? Set.of() : Set.copyOf(recipients);
    }
}
