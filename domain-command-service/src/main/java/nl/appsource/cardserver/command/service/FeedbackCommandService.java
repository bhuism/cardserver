package nl.appsource.cardserver.command.service;

import nl.appsource.cardserver.contracts.model.CreateFeedbackRequest;
import nl.appsource.cardserver.contracts.model.FeedbackDto;
import nl.appsource.cardserver.contracts.util.ContractUtils;
import nl.appsource.cardserver.contracts.util.IdType;
import nl.appsource.cardserver.documents.entity.Feedback;
import nl.appsource.cardserver.documents.mapper.FeedbackDocumentMapper;
import nl.appsource.cardserver.documents.repository.FeedbackRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;

@Service
public class FeedbackCommandService {

    private final FeedbackRepository feedbackRepository;

    public FeedbackCommandService(final FeedbackRepository feedbackRepository) {
        this.feedbackRepository = feedbackRepository;
    }

    public Mono<FeedbackDto> createFeedback(final String playerId, final CreateFeedbackRequest request) {
        final Feedback feedback = new Feedback();
        feedback.setId(ContractUtils.idGen(IdType.FEED, 16));
        feedback.setCreator(playerId);
        feedback.setCreated(Instant.now());
        feedback.setUpdated(Instant.now());
        feedback.setText(request.message());
        return feedbackRepository.save(feedback)
            .map(FeedbackDocumentMapper::toDto);
    }
}
