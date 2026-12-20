package nl.appsource.cardserver.contracts.model;

public enum Suit {

    Clubs(CardColor.BLACK, "♣"),
    Diamonds(CardColor.RED, "♦"),
    Hearts(CardColor.RED, "♥"),
    Spades(CardColor.BLACK, "♠");

    private final CardColor color;
    private final String symbol;

    Suit(final CardColor color, final String symbol) {
        this.color = color;
        this.symbol = symbol;
    }

    public CardColor getColor() {
        return color;
    }

    public String getSymbol() {
        return symbol;
    }
}
