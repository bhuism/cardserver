package nl.appsource.cardserver.query.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.InvitesDto;
import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.query.api.UserQueryApi;
import nl.appsource.cardserver.query.sanitizer.UserVisibilitySanitizer;
import nl.appsource.cardserver.security.PlayerIdResolver;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashSet;
import java.util.Set;

@Slf4j
@RestController
public class UserQueryController implements UserQueryApi {

    private final UserRepository userRepository;
    private final UserVisibilitySanitizer sanitizer;
    private final PlayerIdResolver playerIdResolver;

    public UserQueryController(
        final UserRepository userRepository,
        final UserVisibilitySanitizer sanitizer,
        final PlayerIdResolver playerIdResolver
    ) {
        this.userRepository = userRepository;
        this.sanitizer = sanitizer;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Mono<UserDto> getSelf(final Jwt jwt) {
        log.info("Getting current user");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> userRepository.findById(playerId)
                .switchIfEmpty(Mono.error(new NotFoundException("User not found: " + playerId)))
                .map(sanitizer::toSelf));
    }

    @Override
    public Mono<PublicUserDto> getUser(final String userId) {
        log.info("Getting user {}", userId);
        return userRepository.findById(userId)
            .switchIfEmpty(Mono.error(new NotFoundException("User not found: " + userId)))
            .map(sanitizer::toPublic);
    }

    @Override
    public Flux<PublicUserDto> getFriends(final Jwt jwt) {
        log.info("Getting current user's friends");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMapMany(playerId -> userRepository.getFriends(playerId)
                .map(sanitizer::toPublic));
    }

    @Override
    public Mono<InvitesDto> getInvites(final Jwt jwt) {
        log.info("Getting current user's invites");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(this::computeInvites);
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
