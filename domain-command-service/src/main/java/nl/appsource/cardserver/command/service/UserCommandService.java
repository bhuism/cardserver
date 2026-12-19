package nl.appsource.cardserver.command.service;

import nl.appsource.cardserver.contracts.model.CreateInviteRequest;
import nl.appsource.cardserver.contracts.model.UpdatePreferencesRequest;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.mapper.UserDocumentMapper;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.webflux.ConflictException;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;

@Service
public class UserCommandService {

    private final UserRepository userRepository;
    private final JwtClaimExtractor claimExtractor;
    private final CommandStreamPublisher streamPublisher;

    public UserCommandService(
        final UserRepository userRepository,
        final JwtClaimExtractor claimExtractor,
        final CommandStreamPublisher streamPublisher
    ) {
        this.userRepository = userRepository;
        this.claimExtractor = claimExtractor;
        this.streamPublisher = streamPublisher;
    }

    public Mono<UserDto> loadUser(final Jwt jwt) {
        final String playerId = claimExtractor.extractPlayerId(jwt);
        final Instant now = Instant.now();
        return userRepository.findById(playerId)
            .flatMap(existing -> {
                existing.setLastLogin(now);
                existing.setUpdated(now);
                claimExtractor.extractPhotoUrl(jwt).ifPresent(existing::setPhotoURL);
                return userRepository.save(existing);
            })
            .switchIfEmpty(Mono.defer(() -> {
                final User user = new User();
                user.setId(playerId);
                user.setCreator(playerId);
                user.setSubject(jwt.getSubject());
                user.setEmail(claimExtractor.extractEmail(jwt).orElse(playerId + "@unknown.local"));
                final String name = claimExtractor.extractName(jwt).orElse(playerId);
                user.setName(name);
                user.setDisplayName(name);
                user.setPhotoURL(claimExtractor.extractPhotoUrl(jwt).orElse(null));
                user.setProviderId(jwt.getIssuer() != null ? jwt.getIssuer().toString() : "keycloak");
                user.setLastLogin(now);
                user.setCreated(now);
                user.setUpdated(now);
                user.setInvites(new ArrayList<>());
                return userRepository.save(user);
            }))
            .map(UserDocumentMapper::toDto);
    }

    public Mono<UserDto> updatePreferences(final String playerId, final UpdatePreferencesRequest request) {
        return userRepository.existsByDisplayNameAndIdNot(request.displayName(), playerId)
            .flatMap(exists -> {
                if (Boolean.TRUE.equals(exists)) {
                    return Mono.error(new ConflictException("Display name already in use: " + request.displayName()));
                }
                return userRepository.findById(playerId)
                    .switchIfEmpty(Mono.error(new NotFoundException("User not found: " + playerId)))
                    .flatMap(user -> {
                        user.setDisplayName(request.displayName());
                        user.setSkipAnimation(request.skipAnimation());
                        user.setGameVariant(request.gameVariant());
                        user.setScreenOrientation(request.screenOrientation());
                        user.setTheme(request.theme());
                        user.setAiRisc(request.aiRisc());
                        user.setAutoKnock(request.autoKnock());
                        user.setUpdated(Instant.now());
                        return userRepository.save(user);
                    })
                    .map(UserDocumentMapper::toDto);
            });
    }

    public Mono<UserDto> createInvite(final String playerId, final CreateInviteRequest request) {
        return userRepository.findById(playerId)
            .switchIfEmpty(Mono.error(new NotFoundException("User not found: " + playerId)))
            .flatMap(user -> userRepository.searchInvitees(playerId, request.searchString())
                .map(User::getId)
                .collectList()
                .flatMap(foundIds -> {
                    if (foundIds.isEmpty()) {
                        return Mono.error(new NotFoundException("No invitee found for: " + request.searchString()));
                    }
                    for (final String targetId : foundIds) {
                        if (!user.getInvites().contains(targetId)) {
                            user.getInvites().add(targetId);
                        }
                    }
                    user.setUpdated(Instant.now());
                    return userRepository.save(user);
                }))
            .map(UserDocumentMapper::toDto);
    }

    public Mono<UserDto> deleteInvite(final String playerId, final String targetUserId) {
        return userRepository.findById(playerId)
            .switchIfEmpty(Mono.error(new NotFoundException("User not found: " + playerId)))
            .flatMap(user -> {
                user.getInvites().remove(targetUserId);
                user.setUpdated(Instant.now());
                return userRepository.save(user);
            })
            .map(UserDocumentMapper::toDto);
    }

    public Mono<Void> sendMessage(final String playerId, final UserMessageDto message) {
        final UserMessageDto outbound = new UserMessageDto(playerId, message.recipients(), message.message());
        return streamPublisher.publishUserMessage(outbound).then();
    }
}
