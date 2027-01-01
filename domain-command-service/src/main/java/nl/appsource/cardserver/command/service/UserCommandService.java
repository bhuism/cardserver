package nl.appsource.cardserver.command.service;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.CreateInviteRequest;
import nl.appsource.cardserver.contracts.model.UpdatePreferencesRequest;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.mapper.UserDocumentMapper;
import nl.appsource.cardserver.documents.repository.UserLookup;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.security.CouchbasePlayerIdResolver;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.webflux.BadRequestException;
import nl.appsource.cardserver.webflux.ConflictException;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class UserCommandService {

    private static final Duration DB_TIMEOUT = Duration.ofSeconds(5);

    private final UserRepository userRepository;
    private final JwtClaimExtractor claimExtractor;
    private final CommandStreamPublisher streamPublisher;
    private final CouchbasePlayerIdResolver playerIdResolver;

    public UserCommandService(
        final UserRepository userRepository,
        final JwtClaimExtractor claimExtractor,
        final CommandStreamPublisher streamPublisher,
        final CouchbasePlayerIdResolver playerIdResolver
    ) {
        this.userRepository = userRepository;
        this.claimExtractor = claimExtractor;
        this.streamPublisher = streamPublisher;
        this.playerIdResolver = playerIdResolver;
    }

    public Mono<UserDto> loadUser(final Jwt jwt) {
        final String fallbackId = claimExtractor.extractPlayerId(jwt);
        final String subject = jwt.getSubject();
        final Optional<String> emailOpt = claimExtractor.extractEmail(jwt);
        final String email = emailOpt.orElse(fallbackId + "@unknown.local");
        final Instant now = Instant.now();

        final Mono<User> existingUser = UserLookup.findCanonicalUser(
            userRepository,
            subject,
            emailOpt.orElse(null),
            fallbackId
        );

        return existingUser
            .flatMap(existing -> {
                if (subject != null && !subject.isBlank() && !subject.equals(existing.getSubject())) {
                    existing.setSubject(subject);
                }
                existing.setLastLogin(now);
                existing.setUpdated(now);
                claimExtractor.extractPhotoUrl(jwt).ifPresent(existing::setPhotoURL);
                return userRepository.save(existing);
            })
            .switchIfEmpty(Mono.defer(() -> {
                final User user = new User();
                user.setId(fallbackId);
                user.setCreator(fallbackId);
                user.setSubject(subject);
                user.setEmail(email);
                final String name = claimExtractor.extractName(jwt).orElse(fallbackId);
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
            .flatMap(saved -> playerIdResolver.cacheMapping(subject, saved.getId()).thenReturn(saved))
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
        if (message == null || message.recipients() == null) {
            return Mono.error(new BadRequestException("Message recipients must not be empty"));
        }
        final Set<String> validRecipients = message.recipients().stream()
            .filter(r -> r != null && !r.isBlank())
            .collect(Collectors.toSet());
        if (validRecipients.isEmpty()) {
            return Mono.error(new BadRequestException("Message recipients must not be empty"));
        }
        log.info("Received user message command from player {} to recipients {}", playerId, validRecipients);
        final UserMessageDto outbound = new UserMessageDto(playerId, validRecipients, message.message());
        return streamPublisher.publishUserMessage(outbound).timeout(DB_TIMEOUT).then();
    }
}
