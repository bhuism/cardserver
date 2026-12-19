package nl.appsource.cardserver.command.api;

import jakarta.validation.Valid;
import nl.appsource.cardserver.contracts.model.CreateFeedbackRequest;
import nl.appsource.cardserver.contracts.model.FeedbackDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/feedback")
public interface FeedbackCommandApi {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Mono<FeedbackDto> createFeedback(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody CreateFeedbackRequest request
    );
}
