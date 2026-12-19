package nl.appsource.cardserver.documents.mapper;

import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.documents.entity.Game;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

public final class GameDocumentMapper {

    private GameDocumentMapper() {
    }

    public static GameDto toDto(final Game game) {
        final boolean completed = game.getTurns() != null && game.getTurns().size() >= 32;
        return new GameDto(
            game.getId(),
            game.getVersion(),
            game.getCreator(),
            game.getPlayers(),
            game.getDealer() == null ? 0 : game.getDealer(),
            game.getTrump(),
            game.getGameVariant(),
            game.getAiRisc(),
            game.getBoomId(),
            game.getDealCounter() == null ? 0 : game.getDealCounter(),
            Boolean.TRUE.equals(game.getLastTrickOpen()),
            completed,
            game.getSay(),
            game.getTurns(),
            game.getPlayerCard(),
            game.getRoemGeklopt(),
            game.getCreated(),
            game.getUpdated()
        );
    }

    public static Game toDocument(final GameDto dto) {
        final Game game = new Game();
        game.setId(dto.id());
        game.setVersion(dto.version());
        game.setCreator(dto.creator());
        game.setPlayers(new ArrayList<>(dto.players()));
        game.setDealer(dto.dealer());
        game.setTrump(dto.trump());
        game.setGameVariant(dto.gameVariant());
        game.setAiRisc(dto.aiRisc());
        game.setBoomId(dto.boomId());
        game.setDealCounter(dto.dealCounter());
        game.setLastTrickOpen(dto.lastTrickOpen());
        game.setSay(new HashMap<>(dto.say()));
        game.setTurns(new ArrayList<>(dto.turns()));
        game.setPlayerCard(new HashMap<>(dto.playerCard()));
        game.setRoemGeklopt(new HashSet<>(dto.roemGeklopt()));
        game.setCreated(dto.created());
        game.setUpdated(dto.updated());
        return game;
    }
}
