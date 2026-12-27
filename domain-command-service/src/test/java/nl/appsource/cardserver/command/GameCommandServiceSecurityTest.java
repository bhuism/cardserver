package nl.appsource.cardserver.command;

import nl.appsource.cardserver.command.service.CommandStreamPublisher;
import nl.appsource.cardserver.command.service.GameCommandService;
import nl.appsource.cardserver.contracts.model.CreateGameRequest;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.documents.repository.GameRepository;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.webflux.BadRequestException;
import nl.appsource.cardserver.webflux.ForbiddenException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GameCommandServiceSecurityTest {

    @Test
    void createGameSanitizesOpponentHandsFromResponse() {
        final GameRepository gameRepository = mock(GameRepository.class);
        final UserRepository userRepository = mock(UserRepository.class);
        final CommandStreamPublisher streamPublisher = mock(CommandStreamPublisher.class);

        when(userRepository.findById("p1")).thenReturn(Mono.empty());
        when(gameRepository.save(any(Game.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));

        final GameCommandService service = new GameCommandService(gameRepository, userRepository, streamPublisher);

        StepVerifier.create(service.createGame("p1", new CreateGameRequest(List.of("p1", "p2", "p3", "p4"))))
            .assertNext(dto -> {
                assertEquals(8, dto.playerCard().size());
                assertTrue(dto.playerCard().values().stream().allMatch(idx -> idx == 0));
            })
            .verifyComplete();
    }

    @Test
    void createGameRejectsCreatorNotSeatedAndDuplicatePlayers() {
        final GameCommandService service = new GameCommandService(
            mock(GameRepository.class),
            mock(UserRepository.class),
            mock(CommandStreamPublisher.class)
        );

        StepVerifier.create(service.createGame("outsider", new CreateGameRequest(List.of("p1", "p2", "p3", "p4"))))
            .expectError(ForbiddenException.class)
            .verify();

        StepVerifier.create(service.createGame("p1", new CreateGameRequest(List.of("p1", "p1", "p3", "p4"))))
            .expectError(BadRequestException.class)
            .verify();
    }

    @Test
    void submitGameEventRejectsNonSeatedCreator() {
        final GameRepository gameRepository = mock(GameRepository.class);
        final Game game = new Game();
        game.setId("game-1");
        game.setCreator("spectator-creator");
        game.setPlayers(List.of("p1", "p2", "p3", "p4"));
        when(gameRepository.findById("game-1")).thenReturn(Mono.just(game));

        final GameCommandService service = new GameCommandService(
            gameRepository,
            mock(UserRepository.class),
            mock(CommandStreamPublisher.class)
        );
        final GameEventCommand command = new GameEventCommand(
            UUID.randomUUID(),
            "game-1",
            "spectator-creator",
            GameEventType.SAY,
            null,
            true,
            0L
        );

        StepVerifier.create(service.submitGameEvent("spectator-creator", "game-1", command))
            .expectError(ForbiddenException.class)
            .verify();
    }
}
