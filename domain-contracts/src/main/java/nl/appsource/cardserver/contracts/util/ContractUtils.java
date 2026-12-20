package nl.appsource.cardserver.contracts.util;

import java.security.SecureRandom;
import java.util.Random;
import java.util.Set;

public final class ContractUtils {

    public static final Set<String> AI_USER_IDS = Set.of(
        "2ab5fd69a2796c4740380cd98eb7",
        "2ab5fd69a2796c4740380cd98eb8",
        "2ab5fd69a2796c4740380cd98eb9",
        "2ab5fd69a2796c4740380cd98eba"
    );

    private static final String ID_CHARACTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private static final Random RAND = new SecureRandom();

    private static final Set<String> ADMINS = Set.of(
        "YqI3QttWmwRKgyTIX9Idok1admqp",
        "BbdQWhNJjyfawQhWwWDv1aXncQu2"
    );

    private ContractUtils() {
    }

    public static boolean isAdmin(final String userId) {
        return userId != null && ADMINS.contains(userId);
    }

    public static boolean isAiPlayer(final String userId) {
        return userId != null && AI_USER_IDS.contains(userId);
    }

    public static String idGen(final IdType type, final int length) {
        if (length < 8) {
            throw new IllegalArgumentException("Length must be at least 8");
        }
        final StringBuilder result = new StringBuilder(length + type.getIdentifier().length());
        result.append(type.getIdentifier());
        for (int i = 0; i < length; i++) {
            final int index = RAND.nextInt(ID_CHARACTERS.length());
            result.append(ID_CHARACTERS.charAt(index));
        }
        return result.toString();
    }
}
