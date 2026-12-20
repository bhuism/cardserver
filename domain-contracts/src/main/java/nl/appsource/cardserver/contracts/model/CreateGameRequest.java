package nl.appsource.cardserver.contracts.model;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateGameRequest(
    @NotNull @Size(min = 4, max = 4) List<String> players
) {

    public CreateGameRequest {
        players = players == null ? List.of() : List.copyOf(players);
    }
}
