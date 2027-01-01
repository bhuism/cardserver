package nl.appsource.cardserver.query.service;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.InvitesDto;
import nl.appsource.cardserver.documents.repository.UserRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.LinkedHashSet;
import java.util.Set;

@Slf4j
@Service
public class UserQueryService {

    private final UserRepository userRepository;

    public UserQueryService(final UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public Mono<InvitesDto> computeInvites(final String playerId) {
        log.info("Computing invites for user {}", playerId);
        final Mono<Set<String>> outgoingMono = userRepository.findById(playerId)
            .map(user -> user.getInvites() == null ? Set.<String>of() : Set.copyOf(user.getInvites()))
            .defaultIfEmpty(Set.of());

        final Mono<Set<String>> incomingMono = userRepository.findIncomingInvites(playerId)
            .collectList()
            .map(LinkedHashSet::new);

        return Mono.zip(outgoingMono, incomingMono)
            .map(tuple -> {
                final Set<String> allOutgoing = tuple.getT1();
                final Set<String> allIncoming = tuple.getT2();

                final Set<String> friends = new LinkedHashSet<>();
                final Set<String> pendingOutgoing = new LinkedHashSet<>();
                final Set<String> pendingIncoming = new LinkedHashSet<>();

                for (final String id : allOutgoing) {
                    if (allIncoming.contains(id)) {
                        friends.add(id);
                    } else {
                        pendingOutgoing.add(id);
                    }
                }
                for (final String id : allIncoming) {
                    if (!friends.contains(id)) {
                        pendingIncoming.add(id);
                    }
                }
                return new InvitesDto(pendingIncoming, pendingOutgoing, friends);
            });
    }
}
