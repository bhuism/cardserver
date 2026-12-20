package nl.appsource.cardserver.documents.mapper;

import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.documents.entity.Boom;

import java.util.ArrayList;

public final class BoomDocumentMapper {

    private BoomDocumentMapper() {
    }

    public static BoomDto toDto(final Boom boom) {
        return new BoomDto(
            boom.getId(),
            boom.getVersion(),
            boom.getCreator(),
            boom.getPlayers(),
            boom.getGames(),
            boom.getDealer() == null ? 0 : boom.getDealer(),
            boom.getGameVariant(),
            boom.getAiRisc(),
            boom.getCreated(),
            boom.getUpdated()
        );
    }

    public static Boom toDocument(final BoomDto dto) {
        final Boom boom = new Boom();
        boom.setId(dto.id());
        boom.setVersion(dto.version());
        boom.setCreator(dto.creator());
        boom.setPlayers(new ArrayList<>(dto.players()));
        boom.setGames(new ArrayList<>(dto.games()));
        boom.setDealer(dto.dealer());
        boom.setGameVariant(dto.gameVariant());
        boom.setAiRisc(dto.aiRisc());
        boom.setCreated(dto.created());
        boom.setUpdated(dto.updated());
        return boom;
    }
}
