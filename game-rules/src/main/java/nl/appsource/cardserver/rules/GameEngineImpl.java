package nl.appsource.cardserver.rules;

import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameState;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Rank;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.util.ContractUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static java.util.Comparator.comparing;

public record GameEngineImpl(GameState game) implements GameEngine {

    private static final Comparator<Card> TRUMP_SORTER =
        comparing((final Card c) -> c.getRank().getTrumpValue()).thenComparing(c -> -c.getRank().ordinal());

    private static final Comparator<Card> REGULAR_SORTER =
        comparing((final Card c) -> c.getRank().getStandardValue()).thenComparing(c -> -c.getRank().ordinal());

    public GameEngineImpl {
        Objects.requireNonNull(game, "game must not be null");
    }

    public static GameEngineImpl fromDto(final GameDto dto) {
        return new GameEngineImpl(dto);
    }

    @Override
    public int calcTricksPlayed() {
        return getTurnCount() / 4;
    }

    @Override
    public boolean isFullTrick() {
        return getTurnCount() % 4 == 0 && this.getTurnCount() >= 4;
    }

    @Override
    public List<Card> getTrickCards(final int trickNr) {
        if (trickNr < 0 || trickNr > 7) {
            throw new IllegalArgumentException("Invalid trick nr " + trickNr);
        }
        return game.turns().subList(trickNr * 4, Math.min(getTurnCount(), trickNr * 4 + 4));
    }

    public static Card determineTrickWinningCard(final List<Card> trick, final Suit trump) {
        if (trick.isEmpty()) {
            throw new IllegalArgumentException("Empty trick");
        }
        final boolean troefAanwezig = trick.stream().anyMatch(c -> c.getSuit().equals(trump));
        final Suit requestedSuit = trick.getFirst().getSuit();
        return trick.stream()
            .filter(c -> c.getSuit().equals(troefAanwezig ? trump : requestedSuit))
            .max(troefAanwezig ? TRUMP_SORTER : REGULAR_SORTER)
            .orElseThrow(() -> new IllegalStateException("determineTrickWinningCard() No card found"));
    }

    @Override
    public int determineTrickWinningPlayer(final int trickNr) {
        if (trickNr >= calcTricksPlayed() || trickNr < 0) {
            throw new IllegalArgumentException("no such trick " + trickNr);
        }
        final List<Card> trick = getTrickCards(trickNr);
        final Card winningCard = determineTrickWinningCard(trick, this.game.trump());
        return whoHasCard(winningCard);
    }

    @Override
    public int calcWhoSay() {
        if (isCompleted()) {
            throw new IllegalStateException("Game is already completed");
        }
        final Map<Integer, Boolean> say = game.say();
        if (say == null) {
            return (game.dealer() + 1) % 4;
        }
        if (isErGegaan()) {
            throw new IllegalStateException("Er is al gegaan");
        }
        if (say.size() <= 3) {
            return (game.dealer() + 1 + say.size()) % 4;
        }
        throw new IllegalStateException("Draaien");
    }

    @Override
    public int calcWhoHasTurn() {
        if (isCompleted()) {
            throw new IllegalStateException("Game is already completed");
        }
        if (game.say() == null || !isErGegaan()) {
            throw new IllegalStateException("Nobody went");
        }
        final int laatsteKaart = getTurnCount() % 4;
        if (laatsteKaart != 0) {
            return (whoHasCard(game.turns().getLast()) + 1) % 4;
        }
        if (game.turns().isEmpty()) {
            return (game.dealer() + 1) % 4;
        }
        final int tricksPlayedCount = calcTricksPlayed();
        return determineTrickWinningPlayer(tricksPlayedCount - 1) + getTurnCount() % 4;
    }

    @Override
    public boolean isCompleted() {
        return getTurnCount() >= 32;
    }

    @Override
    public int whoHasCard(final Card card) {
        return game.playerCard().get(card);
    }

    @Override
    public boolean isAiTurn() {
        if (isCompleted() || game.say() == null || !isErGegaan() || game.lastTrickOpen()) {
            return false;
        }
        return ContractUtils.isAiPlayer(game.players().get(calcWhoHasTurn()));
    }

    @Override
    public boolean isAiSay() {
        if (isCompleted()) {
            return false;
        }
        if (isErGegaan() || iedereenHeeftGezegd() || game.lastTrickOpen()) {
            return false;
        }
        return ContractUtils.isAiPlayer(game.players().get(calcWhoSay()));
    }

    @Override
    public GameState getGame() {
        return game;
    }

    @Override
    public boolean isErGegaan() {
        return game.say() != null && game.say().containsValue(Boolean.TRUE);
    }

    @Override
    public boolean niemandIsGegaanEnIedereenHeeftGezegd() {
        return iedereenHeeftGezegd() && !isErGegaan();
    }

    @Override
    public boolean iedereenHeeftGezegd() {
        return game.say() != null && game.say().size() == 4;
    }

    @Override
    public int getTurnCount() {
        return game.turns().size();
    }

    @Override
    public boolean isLastTrick() {
        return getTurnCount() >= 7 * 4;
    }

    @Override
    public String getPartner(final String userId) {
        final int index = game.players().indexOf(userId);
        final int partnerIndex = (index + 2) % 4;
        return game.players().get(partnerIndex);
    }

    @Override
    public String getTrickWinnerId(final List<Card> currentTrick) {
        return this.game.players().get(whoHasCard(determineTrickWinningCard(currentTrick, this.game.trump())));
    }

    @Override
    public int calculateTrickPoints(final int trickNr) {
        return this.getTrickCards(trickNr).stream()
            .map(c -> c.getSuit() == this.game.trump() ? c.getRank().getTrumpValue() : c.getRank().getStandardValue())
            .reduce(0, Integer::sum) + (trickNr == 7 ? 10 : 0);
    }

    @Override
    public int calculateTrickRoem(final int trickNr) {
        final List<Card> trick = this.getTrickCards(trickNr);
        int roem = 0;

        final Map<Rank, Long> countsByRank = trick.stream()
            .collect(Collectors.groupingBy(Card::getRank, Collectors.counting()));

        for (final Map.Entry<Rank, Long> entry : countsByRank.entrySet()) {
            if (entry.getValue() == 4) {
                roem += switch (entry.getKey()) {
                    case ACE, KING, QUEEN -> 100;
                    case JACK -> 200;
                    default -> 0;
                };
            }
        }

        final Map<Suit, List<Card>> cardsBySuit = trick.stream()
            .collect(Collectors.groupingBy(Card::getSuit));

        for (final List<Card> suitCards : cardsBySuit.values()) {
            if (suitCards.size() < 3) {
                continue;
            }
            suitCards.sort(Comparator.comparing(card -> card.getRank().ordinal()));
            boolean isFourInARow = false;
            if (suitCards.size() == 4
                && suitCards.get(0).getRank().ordinal() + 1 == suitCards.get(1).getRank().ordinal()
                && suitCards.get(1).getRank().ordinal() + 1 == suitCards.get(2).getRank().ordinal()
                && suitCards.get(2).getRank().ordinal() + 1 == suitCards.get(3).getRank().ordinal()) {
                roem += 50;
                isFourInARow = true;
            }

            if (!isFourInARow && suitCards.size() >= 3) {
                for (int i = 0; i <= suitCards.size() - 3; i++) {
                    if (suitCards.get(i).getRank().ordinal() + 1 == suitCards.get(i + 1).getRank().ordinal()
                        && suitCards.get(i + 1).getRank().ordinal() + 1 == suitCards.get(i + 2).getRank().ordinal()) {
                        roem += 20;
                        break;
                    }
                }
            }
        }

        final Suit trumpSuit = game.trump();
        if (trick.stream().anyMatch(c -> c.getSuit() == trumpSuit && c.getRank() == Rank.KING)
            && trick.stream().anyMatch(c -> c.getSuit() == trumpSuit && c.getRank() == Rank.QUEEN)) {
            roem += 20;
        }

        return roem;
    }

    @Override
    public Boolean getErIsGegaan() {
        return isErGegaan();
    }

    @Override
    public List<Card> getHuidigeTableCards() {
        return getTrickCards(calcTricksPlayed() == 0 ? 0 : calcTricksPlayed() - (getTurnCount() % 4 == 0 ? 1 : 0));
    }

    @Override
    public Boolean verzaakt(final int slagNr, final int speler) {
        final List<Card> trick = getTrickCards(slagNr);
        final Card playedCard = trick.stream()
            .filter(c -> whoHasCard(c) == speler)
            .findFirst()
            .orElse(null);

        if (playedCard == null) {
            return false;
        }

        final int playerTurnInTrick = trick.indexOf(playedCard);
        if (playerTurnInTrick == 0) {
            return false;
        }

        final Card leadingCard = trick.getFirst();
        final Suit leadingSuit = leadingCard.getSuit();

        final List<Card> initialHand = game.playerCard().entrySet().stream()
            .filter(entry -> entry.getValue().equals(speler))
            .map(Map.Entry::getKey)
            .toList();

        final int turnIndexOfPlayedCard = game.turns().indexOf(playedCard);
        final List<Card> playedByPlayerBefore = game.turns().subList(0, turnIndexOfPlayedCard).stream()
            .filter(c -> whoHasCard(c) == speler)
            .toList();

        final List<Card> handAtTimeOfPlay = new ArrayList<>(initialHand);
        handAtTimeOfPlay.removeAll(playedByPlayerBefore);

        final boolean couldFollowSuit = handAtTimeOfPlay.stream().anyMatch(c -> c.getSuit().equals(leadingSuit));
        if (couldFollowSuit && playedCard.getSuit() != leadingSuit) {
            return true;
        }

        final Suit trumpSuit = game.trump();
        final List<Card> trickBeforePlay = trick.subList(0, playerTurnInTrick);

        Integer currentWinner = null;
        if (!trickBeforePlay.isEmpty()) {
            final Card winningCard = determineTrickWinningCard(trickBeforePlay, trumpSuit);
            currentWinner = whoHasCard(winningCard);
        }

        final boolean partnerIsWinning = currentWinner != null && isPartner(speler, currentWinner);
        final boolean isRotterdams = game.gameVariant() == GameVariant.ROTTERDAMS;

        if (!couldFollowSuit) {
            final boolean hasTrump = handAtTimeOfPlay.stream().anyMatch(c -> c.getSuit() == trumpSuit);
            final boolean mustTrump = isRotterdams || !partnerIsWinning;
            if (mustTrump && hasTrump && playedCard.getSuit() != trumpSuit) {
                return true;
            }
        }

        if (playedCard.getSuit() == trumpSuit) {
            final Card highestTrumpOnTable = trickBeforePlay.stream()
                .filter(c -> c.getSuit() == trumpSuit)
                .max(TRUMP_SORTER)
                .orElse(null);

            if (highestTrumpOnTable != null) {
                final boolean partnerHasHighestTrump = currentWinner != null
                    && isPartner(speler, currentWinner)
                    && whoHasCard(highestTrumpOnTable) == currentWinner;

                final boolean mustOverTrump = isRotterdams || !partnerHasHighestTrump;
                if (mustOverTrump) {
                    final boolean couldOverTrump = handAtTimeOfPlay.stream()
                        .filter(c -> c.getSuit() == trumpSuit)
                        .anyMatch(c -> TRUMP_SORTER.compare(c, highestTrumpOnTable) > 0);
                    if (couldOverTrump && TRUMP_SORTER.compare(playedCard, highestTrumpOnTable) < 0) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private boolean isPartner(final int p1, final int p2) {
        return (p1 + 2) % 4 == p2;
    }
}
