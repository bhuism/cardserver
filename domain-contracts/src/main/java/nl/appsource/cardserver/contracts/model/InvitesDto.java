package nl.appsource.cardserver.contracts.model;

import java.util.Set;

public record InvitesDto(
    Set<String> incoming,
    Set<String> outgoing,
    Set<String> friends
) {

    public InvitesDto {
        incoming = incoming == null ? Set.of() : Set.copyOf(incoming);
        outgoing = outgoing == null ? Set.of() : Set.copyOf(outgoing);
        friends = friends == null ? Set.of() : Set.copyOf(friends);
    }
}
