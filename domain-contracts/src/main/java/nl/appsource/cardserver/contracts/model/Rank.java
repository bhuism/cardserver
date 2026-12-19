package nl.appsource.cardserver.contracts.model;

public enum Rank {

    ACE("A", 11, 11),
    KING("K", 4, 4),
    QUEEN("Q", 3, 3),
    JACK("J", 2, 20),
    TEN("10", 10, 10),
    NINE("9", 0, 14),
    EIGHT("8", 0, 0),
    SEVEN("7", 0, 0);

    private final String symbol;
    private final int standardValue;
    private final int trumpValue;

    Rank(final String symbol, final int standardValue, final int trumpValue) {
        this.symbol = symbol;
        this.standardValue = standardValue;
        this.trumpValue = trumpValue;
    }

    public String getSymbol() {
        return symbol;
    }

    public int getStandardValue() {
        return standardValue;
    }

    public int getTrumpValue() {
        return trumpValue;
    }
}
