package nl.appsource.cardserver.command.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.command.api.FeedbackCommandApi;
import nl.appsource.cardserver.command.service.FeedbackCommandService;
import nl.appsource.cardserver.contracts.model.CreateFeedbackRequest;
import nl.appsource.cardserver.contracts.model.FeedbackDto;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class FeedbackCommandController implements FeedbackCommandApi {

    private final FeedbackCommandService feedbackCommandService;
    private final JwtClaimExtractor claimExtractor;

    public FeedbackCommandController(
        final FeedbackCommandService feedbackCommandService,
        final JwtClaimExtractor claimExtractor
    ) {
        this.feedbackCommandService = feedbackCommandService;
        this.claimExtractor = claimExtractor;
    }

    @Override
    public Mono<FeedbackDto> createFeedback(final Mono<CreateFeedbackRequest> request, final Jwt jwt) {
        log.debug("Creating feedback");
        return request.flatMap(createFeedbackRequest ->
            feedbackCommandService.createFeedback(claimExtractor.extractPlayerId(jwt), createFeedbackRequest)
        );
    }
}
