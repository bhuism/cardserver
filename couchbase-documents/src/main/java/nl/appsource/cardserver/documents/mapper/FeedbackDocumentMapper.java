package nl.appsource.cardserver.documents.mapper;

import nl.appsource.cardserver.contracts.model.FeedbackDto;
import nl.appsource.cardserver.documents.entity.Feedback;

public final class FeedbackDocumentMapper {

    private FeedbackDocumentMapper() {
    }

    public static FeedbackDto toDto(final Feedback feedback) {
        return new FeedbackDto(
            feedback.getId(),
            feedback.getVersion(),
            feedback.getCreator(),
            feedback.getText(),
            feedback.getCreated()
        );
    }

    public static Feedback toDocument(final FeedbackDto dto) {
        final Feedback feedback = new Feedback();
        feedback.setId(dto.id());
        feedback.setVersion(dto.version());
        feedback.setCreator(dto.creator());
        feedback.setText(dto.text());
        feedback.setCreated(dto.created());
        return feedback;
    }
}
