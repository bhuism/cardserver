package nl.appsource.cardserver.contracts.util;

public enum IdType {

    USER("user"),
    GAME("game"),
    BOOM("boom"),
    FEED("feed"),
    EVNT("evnt"),
    SVNT("svnt");

    private final String identifier;

    IdType(final String identifier) {
        this.identifier = identifier;
    }

    public String getIdentifier() {
        return identifier;
    }
}
