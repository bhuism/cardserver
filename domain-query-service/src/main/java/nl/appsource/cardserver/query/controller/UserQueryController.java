package nl.appsource.cardserver.query.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.InvitesDto;
import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.UserProfileDto;
import nl.appsource.cardserver.documents.mapper.UserDocumentMapper;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.query.api.UserQueryApi;
import nl.appsource.cardserver.query.service.UserQueryService;
import nl.appsource.cardserver.security.PlayerIdResolver;
import nl.appsource.cardserver.webflux.ForbiddenException;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class UserQueryController implements UserQueryApi {

    private final UserRepository userRepository;
    private final UserQueryService userQueryService;
    private final PlayerIdResolver playerIdResolver;

    public UserQueryController(
        final UserRepository userRepository,
        final UserQueryService userQueryService,
        final PlayerIdResolver playerIdResolver
    ) {
        this.userRepository = userRepository;
        this.userQueryService = userQueryService;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Mono<UserProfileDto> getUser(final String userId, final Jwt jwt) {
        log.info("Getting user {}", userId);
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> {
                final boolean isSelf = playerId.equals(userId)
                    || (jwt != null && userId.equals(jwt.getSubject()));
                final String targetId = isSelf ? playerId : userId;
                return userRepository.findById(targetId)
                    .switchIfEmpty(Mono.error(new NotFoundException("User not found: " + userId)))
                    .map(user -> isSelf ? UserDocumentMapper.toDto(user) : UserDocumentMapper.toPublicDto(user));
            });
    }

    @Override
    public Flux<PublicUserDto> getFriends(final String userId, final Jwt jwt) {
        log.info("Getting friends for user {}", userId);
        return requireSelf(userId, jwt)
            .flatMapMany(playerId -> userRepository.getFriends(playerId)
                .map(UserDocumentMapper::toPublicDto));
    }

    @Override
    public Mono<InvitesDto> getInvites(final String userId, final Jwt jwt) {
        log.info("Getting invites for user {}", userId);
        return requireSelf(userId, jwt)
            .flatMap(userQueryService::computeInvites);
    }

    private Mono<String> requireSelf(final String userId, final Jwt jwt) {
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> {
                if (!playerId.equals(userId)) {
                    return Mono.error(new ForbiddenException("Cannot access another user's private resource: " + userId));
                }
                return Mono.just(playerId);
            });
    }
}
